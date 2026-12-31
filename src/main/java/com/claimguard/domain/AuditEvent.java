package com.claimguard.domain;

import java.time.LocalDateTime;
import java.util.Map;

public record AuditEvent(
        String claimId,
        int seq,
        String eventType,
        String actor,
        Map<String, Object> payload,
        LocalDateTime createdAt,
        String prevHash,
        String eventHash
) {
}
