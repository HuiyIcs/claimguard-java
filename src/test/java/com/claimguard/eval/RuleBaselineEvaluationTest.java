package com.claimguard.eval;

import com.claimguard.domain.Claim;
import com.claimguard.domain.RuleEvaluation;
import com.claimguard.policy.PolicyStore;
import com.claimguard.rules.RuleEngine;
import com.claimguard.support.TestData;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Offline rule baseline evaluation over the 29 labeled synthetic claims.
 *
 * <p>This is a deterministic baseline, not a live LLM benchmark. The generated
 * report records exactly what was measured.</p>
 */
class RuleBaselineEvaluationTest {

    @Test
    void evaluatesRuleBaselineAndWritesReport() throws Exception {
        RuleEngine engine = new RuleEngine(PolicyStore.loadDefault());
        List<Claim> history = TestData.historyClaims();
        List<TestData.LabeledClaim> labeledClaims = TestData.labeledClaims();

        int routeCorrect = 0;
        int issueSetCorrect = 0;
        int truePositive = 0;
        int falsePositive = 0;
        int falseNegative = 0;
        for (TestData.LabeledClaim labeled : labeledClaims) {
            RuleEvaluation result = engine.evaluate(labeled.claim(), history);
            if (result.routeHint() == labeled.expectedRoute()) {
                routeCorrect++;
            }
            Set<String> expected = Set.copyOf(labeled.expectedIssueCodes());
            Set<String> actual = result.issueCodes();
            if (expected.equals(actual)) {
                issueSetCorrect++;
            }
            for (String code : actual) {
                if (expected.contains(code)) {
                    truePositive++;
                } else {
                    falsePositive++;
                }
            }
            for (String code : expected) {
                if (!actual.contains(code)) {
                    falseNegative++;
                }
            }
        }

        double routeAccuracy = (double) routeCorrect / labeledClaims.size();
        double issueSetAccuracy = (double) issueSetCorrect / labeledClaims.size();
        double precision = divide(truePositive, truePositive + falsePositive);
        double recall = divide(truePositive, truePositive + falseNegative);
        double f1 = precision + recall == 0 ? 0 : 2 * precision * recall / (precision + recall);

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("stage", "rules_only_offline_baseline");
        report.put("dataset", "src/test/resources/data/sample_claims.jsonl");
        report.put("history_dataset", "src/test/resources/data/history_claims.jsonl");
        report.put("total_claims", labeledClaims.size());
        report.put("route_correct", routeCorrect);
        report.put("route_accuracy", routeAccuracy);
        report.put("issue_set_correct", issueSetCorrect);
        report.put("issue_set_accuracy", issueSetAccuracy);
        report.put("issue_true_positive", truePositive);
        report.put("issue_false_positive", falsePositive);
        report.put("issue_false_negative", falseNegative);
        report.put("issue_precision", precision);
        report.put("issue_recall", recall);
        report.put("issue_f1", f1);
        report.put("notes", "Deterministic rule baseline only; no live LLM API call.");

        Path output = Path.of("target", "evaluation", "rule-baseline.json");
        Files.createDirectories(output.getParent());
        ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
        Files.writeString(output, mapper.writeValueAsString(report));

        assertEquals(labeledClaims.size(), routeCorrect);
        assertEquals(labeledClaims.size(), issueSetCorrect);
        assertEquals(1.0, precision);
        assertEquals(1.0, recall);
        assertEquals(1.0, f1);
    }

    private static double divide(int numerator, int denominator) {
        return denominator == 0 ? 1.0 : (double) numerator / denominator;
    }
}
