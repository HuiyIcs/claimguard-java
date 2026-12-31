package com.claimguard.agent;

import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver;
import com.claimguard.domain.Action;
import com.claimguard.domain.Claim;
import com.claimguard.domain.ReviewRecommendation;
import com.claimguard.domain.RuleEvaluation;
import com.claimguard.domain.Severity;
import com.claimguard.policy.PolicyStore;
import com.claimguard.rules.RuleEngine;
import com.claimguard.support.FakeChatModel;
import com.claimguard.support.TestData;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReactAgentReviewerTest {

    @Test
    void agentCallsToolThenReturnsParseableStructuredRecommendation() {
        PolicyStore policyStore = PolicyStore.loadDefault();
        Claim claim = TestData.labeledClaim("CLM-0001");
        RuleEvaluation evaluation = new RuleEngine(policyStore).evaluate(claim, TestData.historyClaims());
        DummyTools tools = new DummyTools();
        FakeChatModel model = new FakeChatModel("""
                {
                  "suggestedAction":"auto_approve",
                  "confidence":0.93,
                  "riskLevel":"low",
                  "missingInfo":[],
                  "policyIds":["POL-MEAL-001"],
                  "rationale":"已核对制度与票据",
                  "requiresHuman":false
                }
                """);
        ReactAgent agent = ReactAgent.builder()
                .name("test_claim_review_agent")
                .model(model)
                .methodTools(tools)
                .systemPrompt("你是测试用报销审核助手。")
                .outputType(AgentReviewOutput.class)
                .saver(new MemorySaver())
                .enableLogging(false)
                .build();
        ReactAgentReviewer reviewer = new ReactAgentReviewer(
                agent, new AgentResponseParser(), policyStore
        );

        ReviewRecommendation recommendation = reviewer.recommend(claim, evaluation);

        assertEquals(Action.AUTO_APPROVE, recommendation.suggestedAction());
        assertEquals(0.93, recommendation.confidence());
        assertEquals(Severity.LOW, recommendation.riskLevel());
        assertEquals(List.of("POL-MEAL-001"), recommendation.policyIds());
        assertFalse(recommendation.requiresHuman());
        assertEquals(1, tools.getClaimCalls.get());
        assertEquals(2, model.callCount());
        assertTrue(model.prompts().stream()
                .flatMap(prompt -> prompt.getInstructions().stream())
                .anyMatch(message -> message instanceof ToolResponseMessage));
    }

    @Test
    void longThreadHistoryStillParsesFinalResponse() {
        PolicyStore policyStore = PolicyStore.loadDefault();
        Claim claim = TestData.labeledClaim("CLM-0001");
        RuleEvaluation evaluation = new RuleEngine(policyStore).evaluate(claim, TestData.historyClaims());
        FakeChatModel model = new FakeChatModel("""
                {"suggestedAction":"human_review","confidence":0.6,
                 "riskLevel":"medium","requiresHuman":true,"policyIds":[]}
                """);
        ReactAgent agent = ReactAgent.builder()
                .name("test_claim_review_agent_2")
                .model(model)
                .methodTools(new DummyTools())
                .systemPrompt("test")
                .outputType(AgentReviewOutput.class)
                .enableLogging(false)
                .build();
        ReviewRecommendation recommendation = new ReactAgentReviewer(
                agent, new AgentResponseParser(), policyStore
        ).recommend(claim, evaluation);
        assertEquals(Action.HUMAN_REVIEW, recommendation.suggestedAction());
        assertTrue(recommendation.requiresHuman());
    }

    static class DummyTools {
        final AtomicInteger getClaimCalls = new AtomicInteger();

        @Tool(name = "get_claim", description = "测试工具：读取报销单")
        public String getClaim(@ToolParam(description = "报销单编号") String claimId) {
            getClaimCalls.incrementAndGet();
            return "{\"claim_id\":\"" + claimId + "\"}";
        }
    }

}
