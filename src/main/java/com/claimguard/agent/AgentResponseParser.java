package com.claimguard.agent;

import com.claimguard.domain.Action;
import com.claimguard.domain.Finding;
import java.util.Map;
import java.util.Set;
import com.claimguard.domain.ReviewRecommendation;
import com.claimguard.domain.Severity;
import com.claimguard.policy.PolicyStore;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class AgentResponseParser {

    private static final Set<String> SEMANTIC_CODES = Set.of(
            "category_mismatch", "personal_use_suspected", "purpose_conflict");

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public ParsedAgentRecommendation parse(String rawResponse, PolicyStore policyStore) {
        if (rawResponse == null || rawResponse.isBlank()) {
            throw new AgentReviewException("agent returned an empty response");
        }
        String json = extractJson(rawResponse);
        AgentReviewOutput output;
        try {
            output = MAPPER.readValue(json, AgentReviewOutput.class);
        } catch (Exception exception) {
            throw new AgentReviewException("failed to parse structured agent output", exception);
        }

        Action action;
        Severity riskLevel;
        try {
            action = Action.fromValue(output.getSuggestedAction());
            riskLevel = Severity.fromValue(output.getRiskLevel());
        } catch (IllegalArgumentException exception) {
            throw new AgentReviewException(exception.getMessage(), exception);
        }
        if (!Double.isFinite(output.getConfidence())
                || output.getConfidence() < 0
                || output.getConfidence() > 1) {
            throw new AgentReviewException("agent confidence is outside [0, 1]");
        }

        List<String> validPolicyIds = new ArrayList<>();
        List<String> invalidPolicyIds = new ArrayList<>();
        for (String policyId : output.getPolicyIds()) {
            if (policyId == null || policyId.isBlank()) {
                continue;
            }
            try {
                policyStore.get(policyId.strip());
                validPolicyIds.add(policyId.strip());
            } catch (IllegalArgumentException exception) {
                invalidPolicyIds.add(policyId.strip());
            }
        }
        List<Finding> findings = new ArrayList<>();
        for (String code : output.getRiskCodes().stream().distinct().toList()) {
            if (code == null || !SEMANTIC_CODES.contains(code) || output.getRationale().isBlank()) {
                throw new AgentReviewException("invalid semantic risk code or missing rationale");
            }
            findings.add(new Finding(code, output.getRationale(), riskLevel, Action.HUMAN_REVIEW,
                    validPolicyIds, null, Map.of("source", "model")));
        }
        boolean requiresHuman = !findings.isEmpty() || output.isRequiresHuman() || !invalidPolicyIds.isEmpty();
        ReviewRecommendation recommendation = new ReviewRecommendation(
                action,
                output.getConfidence(),
                riskLevel,
                findings,
                output.getMissingInfo(),
                validPolicyIds,
                output.getRationale(),
                requiresHuman
        );
        return new ParsedAgentRecommendation(recommendation, invalidPolicyIds);
    }

    private static String extractJson(String raw) {
        String trimmed = raw.strip();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline >= 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3).strip();
            }
        }
        int start = trimmed.indexOf('{');
        int end = trimmed.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new AgentReviewException("agent response does not contain a JSON object");
        }
        return trimmed.substring(start, end + 1);
    }

    public record ParsedAgentRecommendation(
            ReviewRecommendation recommendation,
            List<String> invalidPolicyIds
    ) {
        public ParsedAgentRecommendation {
            invalidPolicyIds = invalidPolicyIds == null ? List.of() : List.copyOf(invalidPolicyIds);
        }
    }
}
