package com.claimguard.web;

import com.claimguard.domain.ReviewerDecision;

public record HumanDecisionRequest(
        Integer expectedVersion,
        String reviewer,
        ReviewerDecision decision,
        String comment
) {
}
