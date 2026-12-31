package com.claimguard.domain;

import java.util.List;

public record AuditVerificationResult(
        String claimId,
        boolean ok,
        int checkedEvents,
        List<String> errors
) {
    public AuditVerificationResult {
        errors = errors == null ? List.of() : List.copyOf(errors);
    }
}
