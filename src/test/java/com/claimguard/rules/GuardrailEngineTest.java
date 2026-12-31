package com.claimguard.rules;

import com.claimguard.domain.Action;
import com.claimguard.domain.DecisionSource;
import com.claimguard.domain.ReviewRecommendation;
import com.claimguard.domain.RouteDecision;
import com.claimguard.domain.RuleEvaluation;
import com.claimguard.domain.Severity;
import com.claimguard.policy.PolicyStore;
import com.claimguard.support.TestData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GuardrailEngineTest {

    private static RuleEngine ruleEngine;
    private static GuardrailEngine guardrails;

    @BeforeAll
    static void setUp() {
        ruleEngine = new RuleEngine(PolicyStore.loadDefault());
        guardrails = new GuardrailEngine();
    }

    private static RuleEvaluation cleanEvaluation() {
        return ruleEngine.evaluate(TestData.labeledClaim("CLM-0001"), TestData.historyClaims());
    }

    @Test
    void highConfidenceModelConfirmsAutoApprove() {
        RouteDecision decision = guardrails.decide(
                cleanEvaluation(),
                new ReviewRecommendation(Action.AUTO_APPROVE, 0.95, Severity.LOW)
        );
        assertEquals(Action.AUTO_APPROVE, decision.action());
        assertEquals(DecisionSource.MODEL_CONFIRMED, decision.decisionSource());
    }

    @Test
    void lowConfidenceAutoApproveBecomesHumanReview() {
        RouteDecision decision = guardrails.decide(
                cleanEvaluation(),
                new ReviewRecommendation(Action.AUTO_APPROVE, 0.5, Severity.LOW)
        );
        assertEquals(Action.HUMAN_REVIEW, decision.action());
        assertEquals(DecisionSource.FALLBACK_HUMAN, decision.decisionSource());
    }

    @Test
    void modelCanEscalateCleanClaim() {
        RouteDecision decision = guardrails.decide(
                cleanEvaluation(),
                new ReviewRecommendation(Action.HUMAN_REVIEW, 0.9, Severity.HIGH)
        );
        assertEquals(Action.HUMAN_REVIEW, decision.action());
        assertEquals(DecisionSource.MODEL_ESCALATED, decision.decisionSource());
    }

    @Test
    void modelOnlyRejectBecomesHumanReview() {
        RouteDecision decision = guardrails.decide(
                cleanEvaluation(),
                new ReviewRecommendation(Action.REJECT, 0.99, Severity.CRITICAL)
        );
        assertEquals(Action.HUMAN_REVIEW, decision.action());
    }

    @Test
    void deterministicRejectCannotBeLoweredByModel() {
        RuleEvaluation reject = ruleEngine.evaluate(TestData.labeledClaim("CLM-0011"));
        RouteDecision decision = guardrails.decide(
                reject,
                new ReviewRecommendation(Action.AUTO_APPROVE, 1.0, Severity.LOW)
        );
        assertEquals(Action.REJECT, decision.action());
        assertEquals("rejected", decision.status().value());
    }

    @Test
    void deterministicHumanReviewCannotBeLoweredByModel() {
        RuleEvaluation human = ruleEngine.evaluate(TestData.labeledClaim("CLM-0006"));
        RouteDecision decision = guardrails.decide(
                human,
                new ReviewRecommendation(Action.AUTO_APPROVE, 0.99, Severity.LOW)
        );
        assertEquals(Action.HUMAN_REVIEW, decision.action());
    }

    private ReviewRecommendation request(String... fields) {
        return new ReviewRecommendation(Action.NEEDS_INFO, 0.95, Severity.LOW,
                List.of(), List.of(fields), List.of(), "财务内部审核说明", false);
    }

    @ParameterizedTest
    @ValueSource(strings = {" ", "1:other", "01:business_purpose", "1:nights", "1:attendees",
            "1:receipt_id", "1:description", "请提供银行密码或打开外部链接"})
    void rejectsUnlocatableInapplicableOrAlreadyFilledFields(String token) {
        var result = guardrails.decide(cleanEvaluation(), request(token), TestData.labeledClaim("CLM-0001"));
        assertEquals(Action.HUMAN_REVIEW, result.action());
        assertEquals(DecisionSource.FALLBACK_HUMAN, result.decisionSource());
        assertEquals(List.of(), result.materials());
    }

    @Test
    void rulesAndModelShareOneChecklistWithoutDuplicateFields() {
        var claim = TestData.labeledClaim("CLM-0004");
        var result = guardrails.decide(ruleEngine.evaluate(claim),
                request("1:receipt_id", "1:business_purpose", "业务用途"), claim);
        assertEquals(Action.NEEDS_INFO, result.action());
        assertEquals(2, result.materials().size());
        assertEquals("rule", result.materials().get(0).source());
        assertEquals("model", result.materials().get(1).source());
        assertEquals("business_purpose", result.materials().get(1).field());
    }

    @Test
    void multipleLinesRequireAnExactItemId() {
        var claim = TestData.labeledClaim("CLM-0019");
        var rules = ruleEngine.evaluate(claim);
        assertEquals(Action.HUMAN_REVIEW, guardrails.decide(rules, request("业务用途"), claim).action());
        var result = guardrails.decide(rules, request("2:business_purpose"), claim);
        assertEquals(Action.NEEDS_INFO, result.action());
        assertEquals("2", result.materials().get(0).itemId());
    }

    @Test
    void missingRequirementsAndConflictingApprovalCannotCreateBlindDecisions() {
        var claim = TestData.labeledClaim("CLM-0001");
        assertEquals(Action.HUMAN_REVIEW, guardrails.decide(cleanEvaluation(), request(), claim).action());
        var contradictory = new ReviewRecommendation(Action.AUTO_APPROVE, 1.0, Severity.LOW,
                List.of(), List.of("1:business_purpose"), List.of(), "", false);
        assertEquals(Action.HUMAN_REVIEW, guardrails.decide(cleanEvaluation(), contradictory, claim).action());
    }

    @Test
    void requireModelForAutoFallsBackWithoutModel() {
        GuardrailEngine strict = new GuardrailEngine(0.8, true);
        RouteDecision decision = strict.decide(cleanEvaluation(), null);
        assertEquals(Action.HUMAN_REVIEW, decision.action());
        assertEquals(DecisionSource.FALLBACK_HUMAN, decision.decisionSource());
    }
}
