package com.claimguard.web;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.claimguard.domain.Claim;
import com.claimguard.persistence.mapper.AuditEventMapper;
import com.claimguard.persistence.mapper.ClaimItemMapper;
import com.claimguard.persistence.mapper.ClaimMapper;
import com.claimguard.persistence.mapper.ReviewTaskMapper;
import com.claimguard.support.TestData;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@org.springframework.security.test.context.support.WithMockUser(username="FIN-001", roles="FINANCE")
@ActiveProfiles("test")
class ClaimApiTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private ClaimMapper claimMapper;
    @Autowired
    private ClaimItemMapper claimItemMapper;
    @Autowired
    private ReviewTaskMapper reviewTaskMapper;
    @Autowired
    private AuditEventMapper auditEventMapper;

    private String token(String account, String password) throws Exception {
        var response = mockMvc.perform(post("/api/login").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new AccountController.Login(account, password))))
                .andExpect(status().isOk()).andReturn().getResponse();
        return "Bearer " + objectMapper.readTree(response.getContentAsByteArray()).get("token").asText();
    }

    @Test
    @org.springframework.security.test.context.support.WithAnonymousUser
    void rejectsMissingInvalidAndForgedCredentials() throws Exception {
        mockMvc.perform(get("/api/claims")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"employee\",\"password\":\"bad\"}")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/me").header("Authorization", token("employee", "test-pass") + "x"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @org.springframework.security.test.context.support.WithAnonymousUser
    void enforcesOwnerAndFinanceBoundariesWithSignedTokens() throws Exception {
        String owner = token("employee", "test-pass");
        String other = token("colleague", "test-two");
        String finance = token("finance", "test-finance");
        String body = objectMapper.writeValueAsString(TestData.labeledClaim("CLM-0001"));
        for (String disallowed : java.util.List.of(other, finance)) {
            mockMvc.perform(post("/api/claims").header("Authorization", disallowed)
                    .header("Idempotency-Key", "scope").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(post("/api/claims").header("Authorization", owner)
                .header("Idempotency-Key", "scope").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        String url = "/api/claims/CLM-0001";
        mockMvc.perform(get(url + "/feedback").header("Authorization", other)).andExpect(status().isNotFound());
        mockMvc.perform(get(url).header("Authorization", other)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/claims").header("Authorization", other)).andExpect(jsonPath("$.length()").value(0));
        for (String permitted : java.util.List.of(owner, finance)) {
            mockMvc.perform(get(url).header("Authorization", permitted)).andExpect(status().isOk());
            mockMvc.perform(get("/api/claims").header("Authorization", permitted))
                    .andExpect(jsonPath("$[0].claim.claim_id").value("CLM-0001"))
                    .andExpect(jsonPath("$[0].request_hash").doesNotExist());
        }
        for (String path : java.util.List.of(url + "/audit", url + "/audit/verify", "/api/reviews/pending", "/api/reviews/received")) {
            mockMvc.perform(get(path).header("Authorization", owner)).andExpect(status().isForbidden());
        }
        for (String action : java.util.List.of("/decision", "/review")) {
            mockMvc.perform(post(url + action).header("Authorization", owner)).andExpect(status().isForbidden());
        }
        mockMvc.perform(post(url + "/review").header("Authorization", finance)).andExpect(status().isOk());
    }

    @Test
    void requiresDescriptionOnBothSubmissionEndpointsAndResubmission() throws Exception {
        var original = TestData.labeledClaim("CLM-0001");
        var owner = user(original.employeeId()).roles("EMPLOYEE");
        var claim = objectMapper.valueToTree(original);
        var item = (com.fasterxml.jackson.databind.node.ObjectNode) claim.path("items").get(0);
        for (String description : java.util.List.of("  ", "a".repeat(301))) {
            item.put("description", description);
            mockMvc.perform(post("/api/claims").with(owner).header("Idempotency-Key", "desc")
                    .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(claim)))
                    .andExpect(status().isBadRequest());
        }
        item.remove("description");
        var body = objectMapper.writeValueAsBytes(java.util.Map.of("claim", claim, "expected_version", 1));
        for (String path : java.util.List.of("/api/applications", "/api/claims/CLM-0001/resubmit")) {
            mockMvc.perform(post(path).with(owner).header("Idempotency-Key", "desc")
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        }
        item.put("description", "文".repeat(300));
        mockMvc.perform(post("/api/claims").with(owner).header("Idempotency-Key", "desc")
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(claim)))
                .andExpect(status().isCreated());
    }

    @Test
    void returnsOnlyMissingMaterialHintsToOwner() throws Exception {
        var original = TestData.labeledClaim("CLM-0001");
        String body = objectMapper.writeValueAsString(original).replace("RCP-1001", "");
        var employee = user(original.employeeId()).roles("EMPLOYEE");
        mockMvc.perform(post("/api/claims").with(employee).header("Idempotency-Key","receipt")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        mockMvc.perform(post("/api/claims/CLM-0001/review")).andExpect(jsonPath("$.claim.status").value("needs_info"));
        mockMvc.perform(get("/api/claims/CLM-0001/feedback").with(employee))
                .andExpect(jsonPath("$.requirements[0]").isNotEmpty())
                .andExpect(jsonPath("$.reason").doesNotExist());
    }

    @Autowired org.springframework.jdbc.core.JdbcTemplate db;

    @Test
    void highValueRequiresOwnDepartmentThenDirector() throws Exception {
        String owner=token("employee","test-pass");
        String lead=token("manager","test-lead");
        String chief=token("director","test-chief");
        String wrong=token("marketing","test-market");
        var claim=objectMapper.valueToTree(TestData.labeledClaim("CLM-0001"));
        ((com.fasterxml.jackson.databind.node.ObjectNode)claim.get("items").get(0)).put("amount",12000);
        mockMvc.perform(post("/api/claims").header("Authorization",owner).header("Idempotency-Key","big")
                .contentType(MediaType.APPLICATION_JSON).content(claim.toString())).andExpect(status().isCreated());
        String url="/api/claims/CLM-0001";
        mockMvc.perform(post(url+"/review").header("Authorization",token("finance","test-finance"))).andExpect(jsonPath("$.claim.approval_role").value("MANAGER"));
        mockMvc.perform(get(url).header("Authorization",wrong)).andExpect(status().isNotFound());
        String approve="{\"expected_version\":1,\"decision\":\"approve\"}";
        for(String bad:java.util.List.of(chief,wrong,token("finance","test-finance"))){
            mockMvc.perform(post(url+"/decision").header("Authorization",bad).contentType(MediaType.APPLICATION_JSON)
                    .content(approve)).andExpect(status().isForbidden());
        }
        mockMvc.perform(post(url+"/decision").header("Authorization",lead).contentType(MediaType.APPLICATION_JSON)
                .content(approve)).andExpect(jsonPath("$.approval_role").value("DIRECTOR"));
        mockMvc.perform(post(url+"/decision").header("Authorization",chief).contentType(MediaType.APPLICATION_JSON)
                .content(approve.replace("1","2"))).andExpect(jsonPath("$.status").value("approved"));
        mockMvc.perform(get(url+"/audit/verify").header("Authorization",token("finance","test-finance"))).andExpect(jsonPath("$.checked_events").value(4)).andExpect(jsonPath("$.ok").value(true));
    }

    @Test
    void resubmissionRetainsOwnerAndCreatesNewReviewThread() throws Exception {
        String owner=token("employee","test-pass");
        String other=token("colleague","test-two");
        String body=objectMapper.writeValueAsString(TestData.labeledClaim("CLM-0001"));
        mockMvc.perform(post("/api/claims").header("Authorization",owner).header("Idempotency-Key","resub")
                .contentType(MediaType.APPLICATION_JSON).content(body.replace("RCP-1001",""))).andExpect(status().isCreated());
        String url="/api/claims/CLM-0001";
        mockMvc.perform(post(url+"/review").header("Authorization",token("finance","test-finance"))).andExpect(jsonPath("$.claim.status").value("needs_info"));
        var out=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(3,3,1),"png",out);
        var request=new ClaimController.Application(TestData.labeledClaim("CLM-0001"),
                java.util.List.of(new com.claimguard.service.Receipts.Upload("1",out.toByteArray())),1);
        var data=objectMapper.writeValueAsBytes(request);
        mockMvc.perform(post(url+"/resubmit").header("Authorization",other).contentType(MediaType.APPLICATION_JSON)
                .content(data)).andExpect(status().isForbidden());
        mockMvc.perform(post(url+"/resubmit").header("Authorization",owner).contentType(MediaType.APPLICATION_JSON)
                .content(data)).andExpect(jsonPath("$.thread_id").value("CLM-0001:v2")).andExpect(jsonPath("$.status").value("received"));
        mockMvc.perform(post(url+"/resubmit").header("Authorization",owner).contentType(MediaType.APPLICATION_JSON)
                .content(data)).andExpect(status().isConflict());
        mockMvc.perform(get(url+"/receipts").header("Authorization",other)).andExpect(status().isNotFound());
        mockMvc.perform(get(url+"/receipts").header("Authorization",owner)).andExpect(jsonPath("$[0].revision").value(2));
        mockMvc.perform(post(url+"/review").header("Authorization",token("finance","test-finance"))).andExpect(jsonPath("$.claim.status").value("auto_approved"));
        mockMvc.perform(get(url+"/audit/verify").header("Authorization",token("finance","test-finance"))).andExpect(jsonPath("$.ok").value(true));
    }

    @Test
    void accountDisableRevokesIssuedToken() throws Exception {
        var admin=token("admin","test-admin");
        String login="staff-"+java.util.UUID.randomUUID().toString();
        var user=new com.claimguard.security.Directory.Change(login,"临时员工","研发部","EMPLOYEE","initial-pass",true,0);
        var response=mockMvc.perform(post("/api/admin/accounts").header("Authorization",admin)
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(user)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.password").doesNotExist()).andReturn();
        String id=objectMapper.readTree(response.getResponse().getContentAsByteArray()).get("id").asText();
        String token=token(login,"initial-pass");
        mockMvc.perform(get("/api/admin/accounts").header("Authorization",token)).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/accounts/"+id).header("Authorization",admin)
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(user).replace("true","false")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/me").header("Authorization",token)).andExpect(status().isUnauthorized());
    }

    @Test
    void onlyFinanceAndDirectorCanCompareCurrentCrossDepartmentReceiptMatches() throws Exception {
        var original = TestData.labeledClaim("CLM-0001");
        var other = new Claim("OTHER", "EMP-006", "市场部", original.submittedDate(), original.items(), "");
        for (var c : java.util.List.of(original, other)) {
            mockMvc.perform(post("/api/claims").with(user(c.employeeId()).roles("EMPLOYEE"))
                    .header("Idempotency-Key", c.claimId()).contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsBytes(c))).andExpect(status().isCreated());
        }
        String path = "/api/claims/CLM-0001/receipt-matches";
        for (var who : java.util.List.of(user("EMP-001").roles("EMPLOYEE"), user("MGR-001").roles("MANAGER"),
                user("ADM-001").roles("ADMIN"))) {
            mockMvc.perform(get(path).with(who)).andExpect(status().isForbidden());
        }
        for (var who : java.util.List.of(user("FIN-001").roles("FINANCE"), user("DIR-001").roles("DIRECTOR"))) {
            mockMvc.perform(get(path).with(who)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].claim_id").value("OTHER"))
                    .andExpect(jsonPath("$[0].receipt_id").value("RCP-1001"))
                    .andExpect(jsonPath("$[0].employee_id").doesNotExist());
        }
        mockMvc.perform(post("/api/claims/OTHER/review"))
                .andExpect(jsonPath("$.decision.findings[0].code").value("duplicate_receipt"));
        mockMvc.perform(post("/api/claims/OTHER/decision").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"expected_version":1,"decision":"reject","comment":"重复提交"}
                        """)).andExpect(status().isOk());
        mockMvc.perform(get(path)).andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(post("/api/claims/CLM-0001/review"))
                .andExpect(jsonPath("$.claim.status").value("auto_approved"));
    }

    @Test
    void invalidImageCannotBeUsedForOcr() throws Exception {
        mockMvc.perform(post("/api/ocr").with(user("EMP-001").roles("EMPLOYEE")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"YWJj\"}")).andExpect(status().isBadRequest());
    }

    @org.junit.jupiter.api.AfterEach
    void clearFiles(){ db.update("DELETE FROM cg_receipt"); }

    @BeforeEach
    void cleanDatabase() {
        auditEventMapper.delete(new LambdaQueryWrapper<>());
        reviewTaskMapper.delete(new LambdaQueryWrapper<>());
        claimItemMapper.delete(new LambdaQueryWrapper<>());
        claimMapper.delete(new LambdaQueryWrapper<>());
    }

    @Test
    void submitEndpointIsIdempotentAndVerifiesAudit() throws Exception {
        Claim claim = TestData.labeledClaim("CLM-0001");
        String body = objectMapper.writeValueAsString(claim);

        mockMvc.perform(post("/api/claims").with(user(claim.employeeId()).roles("EMPLOYEE"))
                        .header("Idempotency-Key", "api-idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(true))
                .andExpect(jsonPath("$.record.claim.claim_id").value("CLM-0001"))
                .andExpect(jsonPath("$.record.status").value("received"));

        mockMvc.perform(post("/api/claims").with(user(claim.employeeId()).roles("EMPLOYEE"))
                        .header("Idempotency-Key", "api-idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(false))
                .andExpect(jsonPath("$.record.claim.claim_id").value("CLM-0001"));

        mockMvc.perform(get("/api/claims/CLM-0001/audit/verify"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.checked_events").value(1));
    }

    @Test
    void reviewEndpointPersistsRuleRouteAndAudit() throws Exception {
        Claim claim = TestData.labeledClaim("CLM-0001");
        mockMvc.perform(post("/api/claims").with(user(claim.employeeId()).roles("EMPLOYEE"))
                        .header("Idempotency-Key", "api-review-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(claim)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/claims/CLM-0001/review"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claim.status").value("auto_approved"))
                .andExpect(jsonPath("$.claim.version").value(1))
                .andExpect(jsonPath("$.decision.action").value("auto_approve"));

        mockMvc.perform(get("/api/claims/CLM-0001/audit"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].event_type").value("claim_submitted"))
                .andExpect(jsonPath("$[1].event_type").value("route_decided"));

        mockMvc.perform(get("/api/claims/CLM-0001/audit/verify"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.checked_events").value(2));
    }

    @Test
    void humanReviewEndpointListsPendingAndApprovesWithVersion() throws Exception {
        Claim claim = TestData.labeledClaim("CLM-0006");
        mockMvc.perform(post("/api/claims").with(user(claim.employeeId()).roles("EMPLOYEE"))
                        .header("Idempotency-Key", "api-human-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(claim)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/claims/CLM-0006/review"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claim.status").value("pending_human_review"))
                .andExpect(jsonPath("$.claim.version").value(1));

        mockMvc.perform(get("/api/reviews/pending"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].claim.claim_id").value("CLM-0006"));

        String decisionBody = """
                {
                  "expected_version": 1,
                  "reviewer": "reviewer-api",
                  "decision": "approve",
                  "comment": "receipt checked"
                }
                """;
        mockMvc.perform(post("/api/claims/CLM-0006/decision")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(decisionBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("approved"))
                .andExpect(jsonPath("$.version").value(2));
        mockMvc.perform(get("/api/claims/CLM-0006/audit"))
                .andExpect(jsonPath("$[2].actor").value("FIN-001"));
        mockMvc.perform(get("/api/claims/CLM-0006/feedback").with(user(claim.employeeId()).roles("EMPLOYEE")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.comment").value("receipt checked"))
                .andExpect(jsonPath("$.actor").doesNotExist());

        mockMvc.perform(post("/api/claims/CLM-0006/decision")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(decisionBody))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/api/claims/CLM-0006/audit/verify"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.checked_events").value(3));
    }

    @Test
    void conflictingClaimIdOrIdempotencyKeyReturnsConflict() throws Exception {
        Claim claim = TestData.labeledClaim("CLM-0001");
        String body = objectMapper.writeValueAsString(claim);
        mockMvc.perform(post("/api/claims").with(user(claim.employeeId()).roles("EMPLOYEE"))
                        .header("Idempotency-Key", "api-conflict-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/claims").with(user(claim.employeeId()).roles("EMPLOYEE"))
                        .header("Idempotency-Key", "api-conflict-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("conflict"));

        Claim changed = new Claim(
                claim.claimId(),
                claim.employeeId(),
                claim.department(),
                claim.submittedDate(),
                claim.items(),
                "changed payload"
        );
        mockMvc.perform(post("/api/claims").with(user(claim.employeeId()).roles("EMPLOYEE"))
                        .header("Idempotency-Key", "api-conflict-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(changed)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("conflict"));
    }

    @Test
    void employeeCanWithdrawAndReviseWhileOldRequestsAreRejected() throws Exception {
        var claim = TestData.labeledClaim("CLM-0006");
        var owner = user(claim.employeeId()).roles("EMPLOYEE");
        String path = "/api/claims/CLM-0006";
        mockMvc.perform(post("/api/claims").with(owner).header("Idempotency-Key","withdraw")
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(claim)))
                .andExpect(status().isCreated());
        mockMvc.perform(post(path + "/review")).andExpect(jsonPath("$.claim.status").value("pending_human_review"));
        String body = "{\"expected_version\":1}";
        mockMvc.perform(post(path + "/withdraw").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(path + "/withdraw").with(user("EMP-001").roles("EMPLOYEE"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        mockMvc.perform(post(path + "/retry").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
        mockMvc.perform(post(path + "/withdraw").with(owner).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.status").value("withdrawn")).andExpect(jsonPath("$.version").value(2));
        mockMvc.perform(post(path + "/decision").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expected_version\":1,\"decision\":\"approve\"}")).andExpect(status().isConflict());
        mockMvc.perform(post(path + "/withdraw").with(owner).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/api/reviews/pending")).andExpect(jsonPath("$").isEmpty());
        mockMvc.perform(post(path + "/resubmit").with(owner).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(java.util.Map.of("expected_version",2,"claim",claim))))
                .andExpect(jsonPath("$.status").value("received")).andExpect(jsonPath("$.thread_id").value("CLM-0006:v3"));
        mockMvc.perform(get(path + "/audit/verify")).andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.checked_events").value(4));
    }

    @Test
    void inboxIsScopedAndReadStateBelongsToOneViewer() throws Exception {
        var claim = TestData.labeledClaim("CLM-0001");
        var owner = user("EMP-001").roles("EMPLOYEE");
        var other = user("EMP-006").roles("EMPLOYEE");
        mockMvc.perform(post("/api/claims").with(owner).header("Idempotency-Key","notice")
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(claim)))
                .andExpect(status().isCreated());
        var inbox = mockMvc.perform(get("/api/notices").with(owner))
                .andExpect(jsonPath("$[0].unread").value(true)).andExpect(jsonPath("$[0].payload").doesNotExist())
                .andReturn().getResponse().getContentAsByteArray();
        var ack = "/api/notices/" + objectMapper.readTree(inbox).get(0).get("id").asLong() + "/read";
        mockMvc.perform(get("/api/notices").with(other)).andExpect(jsonPath("$").isEmpty());
        mockMvc.perform(post(ack).with(other)).andExpect(status().isForbidden());
        mockMvc.perform(post(ack).with(owner)).andExpect(status().isOk());
        mockMvc.perform(post(ack).with(owner)).andExpect(status().isOk());
        mockMvc.perform(get("/api/notices").with(owner)).andExpect(jsonPath("$[0].unread").value(false));
        mockMvc.perform(get("/api/notices")).andExpect(jsonPath("$[0].unread").value(true));
        mockMvc.perform(post("/api/claims/CLM-0001/review")).andExpect(status().isOk());
        mockMvc.perform(get("/api/notices")).andExpect(jsonPath("$").isEmpty());
        mockMvc.perform(post(ack)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/notices").with(owner)).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].unread").value(true));
        mockMvc.perform(post("/api/claims/CLM-0001/withdraw").with(owner)
                .contentType(MediaType.APPLICATION_JSON).content("{\"expected_version\":1}"))
                .andExpect(status().isConflict());
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void roleGapIsVisibleOnlyToAdminAndReplacementInheritsExistingWork() throws Exception {
        var claim = objectMapper.valueToTree(TestData.labeledClaim("CLM-0001"));
        ((com.fasterxml.jackson.databind.node.ObjectNode) claim.at("/items/0")).put("amount",12000);
        mockMvc.perform(post("/api/claims").with(user("EMP-001").roles("EMPLOYEE")).header("Idempotency-Key","gap")
                .contentType(MediaType.APPLICATION_JSON).content(claim.toString())).andExpect(status().isCreated());
        String path = "/api/claims/CLM-0001";
        mockMvc.perform(post(path+"/review")).andExpect(jsonPath("$.claim.approval_role").value("MANAGER"));
        String lead = token("manager","test-lead");
        String admin = token("admin","test-admin");
        var change = java.util.Map.of("username","manager","name","方宁","department","研发部",
                "role","MANAGER","active",false,"revision",0);
        mockMvc.perform(post("/api/admin/accounts/MGR-001").header("Authorization",admin)
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(change)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/notices").header("Authorization",lead)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/coverage").header("Authorization", token("finance", "test-finance")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/coverage").header("Authorization",admin))
                .andExpect(jsonPath("$[0].role").value("MANAGER")).andExpect(jsonPath("$[0].pending").value(1))
                .andExpect(jsonPath("$[0].claim_id").doesNotExist());
        mockMvc.perform(get("/api/notices").header("Authorization",token("marketing","test-market")))
                .andExpect(jsonPath("$").isEmpty());
        var substitute = java.util.Map.of("username","backup","name","接替主管","department","研发部",
                "role","MANAGER","active",true,"password","backup-pass");
        mockMvc.perform(post("/api/admin/accounts").header("Authorization",admin)
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(substitute)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/admin/coverage").header("Authorization",admin)).andExpect(jsonPath("$").isEmpty());
        String newLead = token("backup","backup-pass");
        mockMvc.perform(get("/api/notices").header("Authorization",newLead))
                .andExpect(jsonPath("$[0].claim_id").value("CLM-0001"));
        mockMvc.perform(post(path+"/decision").header("Authorization",newLead)
                .contentType(MediaType.APPLICATION_JSON).content("{\"expected_version\":1,\"decision\":\"approve\"}"))
                .andExpect(jsonPath("$.approval_role").value("DIRECTOR"));
        mockMvc.perform(get("/api/notices").header("Authorization",newLead)).andExpect(jsonPath("$").isEmpty());
        mockMvc.perform(get("/api/notices").header("Authorization",token("director","test-chief")))
                .andExpect(jsonPath("$[0].claim_id").value("CLM-0001"));
    }

    @Test
    void missingClaimReturnsNotFound() throws Exception {
        mockMvc.perform(get("/api/claims/CLM-NOT-EXIST"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("claim_not_found"));
    }
}
