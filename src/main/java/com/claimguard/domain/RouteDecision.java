package com.claimguard.domain;

import java.math.BigDecimal;
import java.util.List;

public record RouteDecision(
        String claimId,
        Action action,
        ClaimStatus status,
        List<Finding> findings,
        List<String> policyIds,
        boolean requiresHuman,
        String reason,
        DecisionSource decisionSource,
        Action modelAction,
        Double confidence,
        BigDecimal totalAmount,
        List<MaterialRequest> materials
) {
    public RouteDecision {
        findings = findings == null ? List.of() : List.copyOf(findings);
        policyIds = policyIds == null ? List.of() : List.copyOf(policyIds);
        reason = reason == null ? "" : reason;
        materials = List.copyOf(materials);
    }
}
