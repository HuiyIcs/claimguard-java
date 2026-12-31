package com.claimguard.domain;

public record PolicyHit(
        String policyId,
        String title,
        String category,
        String text,
        double score,
        String source
) {
}
