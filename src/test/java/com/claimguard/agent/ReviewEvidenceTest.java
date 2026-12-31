package com.claimguard.agent;

import com.claimguard.domain.*;
import com.claimguard.policy.PolicyStore;
import com.claimguard.rules.RuleEngine;
import com.claimguard.support.TestData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ReviewEvidenceTest {
    private final PolicyStore store = PolicyStore.loadDefault();

    private ReviewEvidence forOffice() {
        var claim = TestData.labeledClaim("CLM-0003");
        return new ReviewEvidence(claim, new RuleEngine(store).evaluate(claim, List.of()), store);
    }

    private AgentResponseParser.ParsedAgentRecommendation parsed(String rationale, Severity severity) {
        return new AgentResponseParser.ParsedAgentRecommendation(
                new ReviewRecommendation(Action.AUTO_APPROVE, .95, severity,
                        List.of(), List.of(), List.of(), rationale, false), List.of());
    }

    @Test
    void expenseScopeFiltersHitsAndBindsEvidenceToOneExecution() {
        var evidence = forOffice();
        assertFalse(evidence.prompt().contains("POL-ENT-001"));
        assertTrue(evidence.prompt().contains("POL-APPROVAL-002"));
        var hits = List.of("POL-ENT-001", "POL-MEAL-001", "POL-HOTEL-001", "POL-GEN-002").stream()
                .map(store::get).map(p -> new PolicyHit(p.id(), p.title(), p.category(), p.text(), 1, "test")).toList();
        var request = parsed("核对 POL-GEN-002", Severity.LOW);
        assertTrue(evidence.validate(request).requiresHuman());
        assertEquals(List.of("POL-GEN-002"), evidence.select(hits).stream().map(PolicyHit::policyId).toList());
        assertFalse(evidence.validate(request).requiresHuman());
        assertTrue(forOffice().validate(request).requiresHuman());
    }

    @ParameterizedTest
    @ValueSource(strings={"核对 POL-ENT-001","参考 POL-FAKE-111","适用 POL-HOTEL-001"})
    void invalidInlineCitationsDoNotReachReviewerAsFacts(String rationale) {
        var result = forOffice().validate(parsed(rationale, Severity.LOW));
        assertTrue(result.requiresHuman());
        assertTrue(result.policyIds().isEmpty());
        assertFalse(result.rationale().contains(rationale));
    }

    @Test
    void numericProseIsNotPublishedAsEvidence() {
        var result = forOffice().validate(parsed("175元低于100元，免票据", Severity.LOW));
        assertTrue(result.rationale().isEmpty());
    }

    @Test
    void highRiskAndApprovalConflictNeedsHumanReview() {
        assertTrue(forOffice().validate(parsed("无异常", Severity.CRITICAL)).requiresHuman());
    }
}