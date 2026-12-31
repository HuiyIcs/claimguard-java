package com.claimguard.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public record RuleEvaluation(
        String claimId,
        BigDecimal totalAmount,
        List<Finding> findings,
        Action routeHint,
        boolean requiresHuman,
        List<String> policyIds
) {
    public RuleEvaluation {
        findings = findings == null ? List.of() : List.copyOf(findings);
        policyIds = policyIds == null ? List.of() : List.copyOf(policyIds);
    }

    public Set<String> issueCodes() {
        return findings.stream().map(Finding::code).collect(Collectors.toSet());
    }

    public boolean needsInfo() {
        return routeHint == Action.NEEDS_INFO;
    }
}
