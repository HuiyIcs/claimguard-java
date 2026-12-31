package com.claimguard.domain;

import java.time.LocalDateTime;

public record ClaimRecord(
        Claim claim,
        @com.fasterxml.jackson.annotation.JsonIgnore String idempotencyKey,
        @com.fasterxml.jackson.annotation.JsonIgnore String requestHash,
        ClaimStatus status,
        int version,
        String threadId,
        String approvalRole,
        boolean reviewing,
        boolean retryable,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
