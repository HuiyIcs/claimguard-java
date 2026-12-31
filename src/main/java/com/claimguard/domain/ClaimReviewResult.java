package com.claimguard.domain;

public record ClaimReviewResult(
        ClaimRecord claim,
        RouteDecision decision
) {
}
