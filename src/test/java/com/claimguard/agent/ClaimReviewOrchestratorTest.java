package com.claimguard.agent;

import com.claimguard.domain.Action;
import com.claimguard.domain.Claim;
import com.claimguard.domain.ReviewRecommendation;
import com.claimguard.domain.RouteDecision;
import com.claimguard.domain.Severity;
import com.claimguard.policy.PolicyStore;
import com.claimguard.rules.GuardrailEngine;
import com.claimguard.rules.RuleEngine;
import com.claimguard.support.TestData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClaimReviewOrchestratorTest {

    private static RuleEngine ruleEngine;
    private static GuardrailEngine guardrails;

    @BeforeAll
    static void setUp() {
        RuleEngine engine = new RuleEngine(PolicyStore.loadDefault());
        ruleEngine = engine;
        guardrails = new GuardrailEngine();
    }

    @Test
    void cleanClaimCanBeConfirmedByHighConfidenceAgent() {
        Claim claim = TestData.labeledClaim("CLM-0001");
        LlmReviewAgent agent = (ignored, evaluation) ->
                new ReviewRecommendation(Action.AUTO_APPROVE, 0.95, Severity.LOW);
        ClaimReviewOrchestrator orchestrator = new ClaimReviewOrchestrator(
                ruleEngine, guardrails, agent, true
        );
        RouteDecision decision = orchestrator.review(claim, TestData.historyClaims());
        assertEquals(Action.AUTO_APPROVE, decision.action());
    }

    @Test
    void agentCanEscalateCleanClaim() {
        Claim claim = TestData.labeledClaim("CLM-0001");
        LlmReviewAgent agent = (ignored, evaluation) ->
                new ReviewRecommendation(Action.HUMAN_REVIEW, 0.9, Severity.HIGH);
        ClaimReviewOrchestrator orchestrator = new ClaimReviewOrchestrator(
                ruleEngine, guardrails, agent, true
        );
        assertEquals(Action.HUMAN_REVIEW, orchestrator.review(claim, TestData.historyClaims()).action());
    }

    @Test
    void agentFailureFailsClosedToHumanReview() {
        Claim claim = TestData.labeledClaim("CLM-0001");
        LlmReviewAgent agent = (ignored, evaluation) -> {
            throw new AgentReviewException("model unavailable");
        };
        ClaimReviewOrchestrator orchestrator = new ClaimReviewOrchestrator(
                ruleEngine, guardrails, agent, true
        );
        RouteDecision decision = orchestrator.review(claim, TestData.historyClaims());
        assertEquals(Action.HUMAN_REVIEW, decision.action());
        assertTrue(decision.reason().contains("Agent 审核不可用"));
        assertEquals(com.claimguard.domain.DecisionSource.FALLBACK_HUMAN, decision.decisionSource());
        org.junit.jupiter.api.Assertions.assertNull(decision.modelAction());
        org.junit.jupiter.api.Assertions.assertNull(decision.confidence());
    }

    @Test
    void hardRejectDoesNotCallModel() {
        Claim claim = TestData.labeledClaim("CLM-0011");
        AtomicInteger calls = new AtomicInteger();
        LlmReviewAgent agent = (ignored, evaluation) -> {
            calls.incrementAndGet();
            return new ReviewRecommendation(Action.AUTO_APPROVE, 1.0, Severity.LOW);
        };
        ClaimReviewOrchestrator orchestrator = new ClaimReviewOrchestrator(
                ruleEngine, guardrails, agent, true
        );
        assertEquals(Action.REJECT, orchestrator.review(claim, TestData.historyClaims()).action());
        assertEquals(0, calls.get());
    }

    @Test
    void disabledAgentFallsBackToRulesOnly() {
        Claim claim = TestData.labeledClaim("CLM-0001");
        AtomicInteger calls = new AtomicInteger();
        LlmReviewAgent agent = (ignored, evaluation) -> {
            calls.incrementAndGet();
            return new ReviewRecommendation(Action.HUMAN_REVIEW, 0.9, Severity.HIGH);
        };
        ClaimReviewOrchestrator orchestrator = new ClaimReviewOrchestrator(
                ruleEngine, guardrails, agent, false
        );
        assertEquals(Action.AUTO_APPROVE, orchestrator.review(claim, TestData.historyClaims()).action());
        assertEquals(0, calls.get());
    }
}
