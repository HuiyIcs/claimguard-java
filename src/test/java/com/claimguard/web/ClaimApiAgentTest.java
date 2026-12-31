package com.claimguard.web;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.claimguard.domain.Claim;
import com.claimguard.persistence.mapper.AuditEventMapper;
import com.claimguard.persistence.mapper.ClaimItemMapper;
import com.claimguard.persistence.mapper.ClaimMapper;
import com.claimguard.persistence.mapper.ReviewTaskMapper;
import com.claimguard.support.FakeChatModel;
import com.claimguard.support.TestData;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "claimguard.agent.enabled=true")
@AutoConfigureMockMvc
@org.springframework.security.test.context.support.WithMockUser(username="FIN-001", roles="FINANCE")
@ActiveProfiles("test")
@Import(ClaimApiAgentTest.FakeModelConfiguration.class)
class ClaimApiAgentTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private FakeChatModel fakeChatModel;
    @Autowired
    private ClaimMapper claimMapper;
    @Autowired
    private ClaimItemMapper claimItemMapper;
    @Autowired
    private ReviewTaskMapper reviewTaskMapper;
    @Autowired
    private AuditEventMapper auditEventMapper;

    @BeforeEach
    void cleanDatabase() {
        fakeChatModel.reset();
        auditEventMapper.delete(new LambdaQueryWrapper<>());
        reviewTaskMapper.delete(new LambdaQueryWrapper<>());
        claimItemMapper.delete(new LambdaQueryWrapper<>());
        claimMapper.delete(new LambdaQueryWrapper<>());
    }

    @Test
    void concurrentReviewsStartOnlyOneAgentLoop() throws Exception {
        var claim = TestData.labeledClaim("CLM-0001");
        mockMvc.perform(post("/api/claims").with(user(claim.employeeId()).roles("EMPLOYEE"))
                .header("Idempotency-Key", "agent-race")
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(claim)))
                .andExpect(status().isCreated());
        String path = "/api/claims/CLM-0001";
        var entered = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        fakeChatModel.onFirstCall(() -> {
            entered.countDown();
            try {
                if (!finish.await(20, TimeUnit.SECONDS)) throw new IllegalStateException("review timeout");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        });
        var pool = Executors.newSingleThreadExecutor();
        try {
            var first = pool.submit(() -> mockMvc.perform(post(path + "/review")
                            .with(user("FIN-002").roles("FINANCE"))).andReturn().getResponse().getStatus());
            assertTrue(entered.await(10, TimeUnit.SECONDS));
            mockMvc.perform(get(path)).andExpect(jsonPath("$.reviewing").value(true))
                    .andExpect(jsonPath("$.review_token").doesNotExist())
                    .andExpect(jsonPath("$.review_until").doesNotExist());
            mockMvc.perform(post(path + "/review")).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("review_in_progress"));
            mockMvc.perform(post(path + "/withdraw").with(user(claim.employeeId()).roles("EMPLOYEE"))
                    .contentType(MediaType.APPLICATION_JSON).content("{\"expected_version\":0}"))
                    .andExpect(status().isConflict());
            assertEquals(1, fakeChatModel.callCount());
            finish.countDown();
            assertEquals(200, first.get(10, TimeUnit.SECONDS));
            assertEquals(2, fakeChatModel.callCount()); // get_claim + final answer, one Agent loop
            mockMvc.perform(get(path + "/audit/verify")).andExpect(jsonPath("$.ok").value(true))
                    .andExpect(jsonPath("$.checked_events").value(2));
        } finally {
            finish.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(15, TimeUnit.SECONDS));
        }
    }

    @Test
    void reviewEndpointUsesReactAgentToolLoopWithFakeModel() throws Exception {
        Claim claim = TestData.labeledClaim("CLM-0001");
        mockMvc.perform(post("/api/claims").with(user(claim.employeeId()).roles("EMPLOYEE"))
                        .header("Idempotency-Key", "api-agent-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(claim)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/claims/CLM-0001/review"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claim.status").value("auto_approved"))
                .andExpect(jsonPath("$.decision.action").value("auto_approve"))
                .andExpect(jsonPath("$.decision.decision_source").value("model_confirmed"));

        assertEquals(2, fakeChatModel.callCount());
        assertTrue(fakeChatModel.prompts().get(1).getInstructions().stream()
                .filter(ToolResponseMessage.class::isInstance)
                .map(ToolResponseMessage.class::cast)
                .flatMap(message -> message.getResponses().stream())
                .anyMatch(response -> response.responseData().contains("\"claimId\":\"CLM-0001\"")));
        assertEquals("CLM-0001", claimMapper.selectOne(
                new LambdaQueryWrapper<com.claimguard.persistence.entity.ClaimEntity>()
                        .eq(com.claimguard.persistence.entity.ClaimEntity::getClaimId, "CLM-0001")
        ).getClaimId());
    }

    @Test
    void modelOnlySupplementReachesOwnerAndExpiresOnResubmission() throws Exception {
        var claim = TestData.labeledClaim("CLM-0001");
        var employee = user(claim.employeeId()).roles("EMPLOYEE");
        String path = "/api/claims/CLM-0001";
        fakeChatModel.respondWith("""
                {"suggestedAction":"needs_info","confidence":0.9,"riskLevel":"low",
                 "missingInfo":["1:business_purpose","1:business_purpose"],
                 "rationale":"仅财务可见的审核说明","policyIds":["POL-MEAL-001"],"requiresHuman":false}
                """);
        mockMvc.perform(post("/api/claims").with(employee).header("Idempotency-Key", "missing-model")
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(claim)))
                .andExpect(status().isCreated());
        mockMvc.perform(post(path + "/review")).andExpect(status().isOk())
                .andExpect(jsonPath("$.claim.status").value("needs_info"));
        var body = mockMvc.perform(get(path + "/feedback").with(employee))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requirements.length()").value(1))
                .andExpect(jsonPath("$.materials[0].field").value("business_purpose"))
                .andExpect(jsonPath("$.materials[0].item_id").value("1"))
                .andExpect(jsonPath("$.materials[0].source").value("model"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(body.contains("业务用途"));
        assertFalse(body.contains("仅财务可见") || body.contains("POL-MEAL"));
        mockMvc.perform(get(path + "/feedback").with(user("EMP-006").roles("EMPLOYEE")))
                .andExpect(status().isNotFound());
        var updated = objectMapper.valueToTree(claim);
        ((com.fasterxml.jackson.databind.node.ObjectNode) updated.get("items").get(0))
                .put("business_purpose", "项目交付团队工作餐");
        mockMvc.perform(post(path + "/resubmit").with(employee).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(java.util.Map.of("claim", updated, "expected_version", 1))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("received"));
        mockMvc.perform(get(path + "/feedback").with(employee))
                .andExpect(jsonPath("$.requirements").isEmpty()).andExpect(jsonPath("$.materials").isEmpty());
        mockMvc.perform(get(path + "/audit/verify")).andExpect(jsonPath("$.ok").value(true));
    }

    @Test
    void manualReturnDoesNotPublishUnconfirmedSuggestions() throws Exception {
        var sample = TestData.labeledClaim("CLM-0001");
        var owner = user(sample.employeeId()).roles("EMPLOYEE");
        String path = "/api/claims/CLM-0001";
        fakeChatModel.respondWith("""
                {"suggestedAction":"needs_info","confidence":0.8,"riskLevel":"medium",
                 "missingInfo":["1:business_purpose"],"requiresHuman":true}
                """);
        mockMvc.perform(post("/api/claims").with(owner).header("Idempotency-Key", "manual-request")
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(sample)))
                .andExpect(status().isCreated());
        mockMvc.perform(post(path + "/review")).andExpect(status().isOk())
                .andExpect(jsonPath("$.claim.status").value("pending_human_review"))
                .andExpect(jsonPath("$.decision.materials[0].field").value("business_purpose"));
        mockMvc.perform(post(path + "/decision").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expected_version":1,"decision":"request_info","comment":"请上传清晰票据"}
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(get(path + "/feedback").with(owner))
                .andExpect(jsonPath("$.comment").value("请上传清晰票据"))
                .andExpect(jsonPath("$.materials").isEmpty())
                .andExpect(jsonPath("$.requirements").isEmpty());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void onlyTechnicalFailureAllowsOneVersionedRetry(boolean failsAgain) throws Exception {
        var sample = TestData.labeledClaim("CLM-0001");
        var owner = user(sample.employeeId()).roles("EMPLOYEE");
        var path = "/api/claims/CLM-0001";
        mockMvc.perform(post("/api/claims").with(owner).header("Idempotency-Key","technical")
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(sample)))
                .andExpect(status().isCreated());
        fakeChatModel.respondWith("invalid model output");
        mockMvc.perform(post(path + "/review")).andExpect(jsonPath("$.claim.status").value("pending_human_review"))
                .andExpect(jsonPath("$.claim.retryable").value(true));
        String body = "{\"expected_version\":1}";
        mockMvc.perform(post(path+"/retry").with(owner).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(path+"/retry").contentType(MediaType.APPLICATION_JSON).content("{\"expected_version\":0}"))
                .andExpect(status().isConflict());
        if (!failsAgain) fakeChatModel.reset();
        mockMvc.perform(post(path+"/retry").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.claim.thread_id").value("CLM-0001:v2"))
                .andExpect(jsonPath("$.claim.version").value(3)).andExpect(jsonPath("$.claim.retryable").value(false))
                .andExpect(jsonPath("$.claim.status").value(failsAgain ? "pending_human_review" : "auto_approved"));
        mockMvc.perform(post(path+"/retry").contentType(MediaType.APPLICATION_JSON).content("{\"expected_version\":3}"))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/api/reviews/pending")).andExpect(jsonPath("$.length()").value(failsAgain ? 1 : 0));
        mockMvc.perform(get(path + "/audit/verify")).andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.checked_events").value(4));
        if (failsAgain) mockMvc.perform(post(path+"/decision").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expected_version\":3,\"decision\":\"approve\"}"))
                .andExpect(jsonPath("$.status").value("approved"));
    }

    @Test
    void inapplicablePolicyCannotBecomeEvidenceOrRetry() throws Exception {
        var claim = TestData.labeledClaim("CLM-0001");
        fakeChatModel.respondWith("""
                {"suggestedAction":"auto_approve","confidence":0.98,"riskLevel":"low",
                 "policyIds":["POL-ENT-001"],"rationale":"参照客户招待条款","requiresHuman":false}
                """);
        mockMvc.perform(post("/api/claims").with(user(claim.employeeId()).roles("EMPLOYEE"))
                .header("Idempotency-Key","wrong-policy").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(claim))).andExpect(status().isCreated());
        var result = mockMvc.perform(post("/api/claims/CLM-0001/review"))
                .andExpect(jsonPath("$.claim.status").value("pending_human_review"))
                .andExpect(jsonPath("$.claim.retryable").value(false))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(result.contains("已隔离"));
        assertFalse(result.contains("POL-ENT-001"));
    }

    @TestConfiguration
    static class FakeModelConfiguration {

        @Bean
        @Primary
        FakeChatModel fakeChatModel() {
            return new FakeChatModel("""
                    {
                      "suggestedAction": "auto_approve",
                      "confidence": 0.93,
                      "riskLevel": "low",
                      "missingInfo": [],
                      "policyIds": ["POL-MEAL-001"],
                      "rationale": "已核对制度与票据",
                      "requiresHuman": false
                    }
                    """);
        }
    }
}
