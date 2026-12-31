package com.claimguard.agent;

import com.claimguard.domain.Action;
import com.claimguard.domain.ReviewRecommendation;
import com.claimguard.domain.Severity;
import com.claimguard.policy.PolicyStore;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentResponseParserTest {

    private static PolicyStore policyStore;
    private final AgentResponseParser parser = new AgentResponseParser();

    private static final String RISK = """
            {"suggested_action":"auto_approve","confidence":0.99,"risk_level":"high",
             "risk_codes":["personal_use_suspected","personal_use_suspected"],
             "rationale":"办公用品说明中提到送给家人的礼物"}
            """;

    @Test
    void semanticRiskOverridesAutoApprovalAndKeepsSource() {
        var rec = parser.parse(RISK, policyStore).recommendation();
        var rules = new com.claimguard.rules.RuleEngine(policyStore)
                .evaluate(com.claimguard.support.TestData.labeledClaim("CLM-0001"), java.util.List.of());
        assertEquals(Action.AUTO_APPROVE, rules.routeHint());
        var decision = new com.claimguard.rules.GuardrailEngine().decide(rules, rec);
        assertEquals(Action.HUMAN_REVIEW, decision.action());
        assertEquals(1, decision.findings().size());
        assertEquals("model", decision.findings().get(0).details().get("source"));
        assertEquals("personal_use_suspected", decision.findings().get(0).code());
    }

    @Test
    void modelCannotImpersonateRuleCodes() {
        assertThrows(AgentReviewException.class, () ->
                parser.parse(RISK.replace("personal_use_suspected", "duplicate_receipt"), policyStore));
    }

    @Test
    void semanticRiskNeedsRationale() {
        assertThrows(AgentReviewException.class, () ->
                parser.parse(RISK.replace("办公用品说明中提到送给家人的礼物", ""), policyStore));
    }

    @BeforeAll
    static void setUp() {
        policyStore = PolicyStore.loadDefault();
    }

    @Test
    void parsesCamelCaseStructuredOutputAndRejectsUnknownCitations() {
        String raw = """
                {
                  "suggestedAction": "human_review",
                  "confidence": 0.88,
                  "riskLevel": "high",
                  "missingInfo": ["住宿晚数"],
                  "policyIds": ["POL-MEAL-001", "POL-UNKNOWN-999"],
                  "rationale": "餐饮信息与制度条款不一致",
                  "requiresHuman": false
                }
                """;
        AgentResponseParser.ParsedAgentRecommendation parsed = parser.parse(raw, policyStore);
        ReviewRecommendation recommendation = parsed.recommendation();

        assertEquals(Action.HUMAN_REVIEW, recommendation.suggestedAction());
        assertEquals(0.88, recommendation.confidence());
        assertEquals(Severity.HIGH, recommendation.riskLevel());
        assertEquals(java.util.List.of("POL-MEAL-001"), recommendation.policyIds());
        assertTrue(recommendation.requiresHuman());
        assertEquals(java.util.List.of("POL-UNKNOWN-999"), parsed.invalidPolicyIds());
    }

    @Test
    void parsesSnakeCaseAndCodeFence() {
        String raw = """
                ```json
                {
                  "suggested_action": "auto_approve",
                  "confidence": 0.91,
                  "risk_level": "low",
                  "missing_info": [],
                  "policy_ids": ["POL-RCPT-001"],
                  "rationale": "票据与制度均满足",
                  "requires_human": false
                }
                ```
                """;
        AgentResponseParser.ParsedAgentRecommendation parsed = parser.parse(raw, policyStore);
        assertEquals(Action.AUTO_APPROVE, parsed.recommendation().suggestedAction());
        assertFalse(parsed.recommendation().requiresHuman());
        assertEquals(java.util.List.of("POL-RCPT-001"), parsed.recommendation().policyIds());
    }

    @Test
    void rejectsMalformedStructuredOutput() {
        assertThrows(AgentReviewException.class, () -> parser.parse("not json", policyStore));
    }

    @Test
    void rejectsInvalidAction() {
        String raw = """
                {"suggestedAction":"refund","confidence":0.9,"riskLevel":"low","requiresHuman":false}
                """;
        assertThrows(AgentReviewException.class, () -> parser.parse(raw, policyStore));
    }

    @Test
    void rejectsConfidenceOutsideRange() {
        String raw = """
                {"suggestedAction":"auto_approve","confidence":1.5,"riskLevel":"low","requiresHuman":false}
                """;
        assertThrows(AgentReviewException.class, () -> parser.parse(raw, policyStore));
    }
}
