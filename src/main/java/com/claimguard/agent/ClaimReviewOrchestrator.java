package com.claimguard.agent;

import com.claimguard.domain.Action;
import com.claimguard.domain.Claim;
import com.claimguard.domain.ReceiptUse;
import com.claimguard.domain.ReviewRecommendation;
import com.claimguard.domain.RouteDecision;
import com.claimguard.domain.RuleEvaluation;
import com.claimguard.domain.DecisionSource;
import com.claimguard.domain.ClaimStatus;
import com.claimguard.rules.GuardrailEngine;
import com.claimguard.rules.RuleEngine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Orchestrates the deterministic rule check, the LLM review and the final
 * guardrail. The model is never allowed to lower a deterministic route.
 */
@Service
public class ClaimReviewOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(ClaimReviewOrchestrator.class);

    private final RuleEngine ruleEngine;
    private final GuardrailEngine guardrailEngine;
    private final LlmReviewAgent llmReviewAgent;
    private final boolean agentEnabled;

    public ClaimReviewOrchestrator(
            RuleEngine ruleEngine,
            GuardrailEngine guardrailEngine,
            LlmReviewAgent llmReviewAgent,
            @Value("${claimguard.agent.enabled:true}") boolean agentEnabled
    ) {
        this.ruleEngine = ruleEngine;
        this.guardrailEngine = guardrailEngine;
        this.llmReviewAgent = llmReviewAgent;
        this.agentEnabled = agentEnabled;
    }

    public RouteDecision review(Claim claim, List<Claim> existingClaims) {
        return review(claim, ReceiptUse.fromClaims(existingClaims), claim.claimId());
    }

    public RouteDecision review(Claim claim, List<ReceiptUse> matches, String threadId) {
        RuleEvaluation ruleEvaluation = ruleEngine.evaluateWithReceipts(claim, matches);
        if (!agentEnabled || ruleEvaluation.routeHint() == Action.REJECT) {
            return guardrailEngine.decide(ruleEvaluation, null);
        }
        try {
            ReviewRecommendation recommendation = llmReviewAgent.recommend(claim, ruleEvaluation,threadId);
            return guardrailEngine.decide(ruleEvaluation, recommendation, claim);
        } catch (RuntimeException exception) {
            log.warn("Agent review unavailable for claim {}, falling back to human review",
                    claim.claimId(), exception);
            return new RouteDecision(
                    claim.claimId(), Action.HUMAN_REVIEW, ClaimStatus.PENDING_HUMAN_REVIEW,
                    ruleEvaluation.findings(), ruleEvaluation.policyIds(), true,
                    "Agent 审核不可用，按保守策略转人工复核。",
                    DecisionSource.FALLBACK_HUMAN, null, null, ruleEvaluation.totalAmount(),
                    guardrailEngine.decide(ruleEvaluation).materials()
            );
        }
    }

    public RouteDecision review(Claim claim) {
        return review(claim, List.of());
    }
}
