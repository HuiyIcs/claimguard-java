package com.claimguard.domain;

import java.util.List;

public record ReviewRecommendation(
        Action suggestedAction,
        double confidence,
        Severity riskLevel,
        List<Finding> findings,
        List<String> missingInfo,
        List<String> policyIds,
        String rationale,
        boolean requiresHuman
) {
    public ReviewRecommendation {
        if (suggestedAction == null || riskLevel == null) {
            throw new IllegalArgumentException("action and risk level must not be null");
        }
        if (!Double.isFinite(confidence) || confidence < 0 || confidence > 1) {
            throw new IllegalArgumentException("confidence must be in [0, 1]");
        }
        findings = findings == null ? List.of() : List.copyOf(findings);
        missingInfo = missingInfo == null ? List.of() : List.copyOf(missingInfo);
        policyIds = policyIds == null ? List.of() : List.copyOf(policyIds);
        rationale = rationale == null ? "" : rationale;
    }

    public ReviewRecommendation(Action suggestedAction, double confidence, Severity riskLevel) {
        this(suggestedAction, confidence, riskLevel, List.of(), List.of(), List.of(), "", false);
    }
}
