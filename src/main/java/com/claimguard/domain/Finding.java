package com.claimguard.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record Finding(
        String code,
        String message,
        Severity severity,
        Action action,
        List<String> policyIds,
        String itemId,
        Map<String, Object> details
) {
    public Finding {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("finding code must not be blank");
        }
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("finding message must not be blank");
        }
        if (severity == null || action == null) {
            throw new IllegalArgumentException("severity and action must not be null");
        }
        policyIds = policyIds == null ? List.of() : List.copyOf(policyIds);
        details = details == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(details));
    }

    public static Finding of(
            String code,
            String message,
            Severity severity,
            Action action,
            String policyId,
            String itemId,
            Map<String, Object> details
    ) {
        return new Finding(
                code,
                message,
                severity,
                action,
                policyId == null ? List.of() : List.of(policyId),
                itemId,
                details
        );
    }
}
