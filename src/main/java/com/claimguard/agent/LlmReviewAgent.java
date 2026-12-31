package com.claimguard.agent;

import com.claimguard.domain.Claim;
import com.claimguard.domain.ReviewRecommendation;
import com.claimguard.domain.RuleEvaluation;

public interface LlmReviewAgent {
    ReviewRecommendation recommend(Claim claim, RuleEvaluation ruleEvaluation);
    default ReviewRecommendation recommend(Claim claim,RuleEvaluation evaluation,String threadId){
        return recommend(claim,evaluation);
    }
}
