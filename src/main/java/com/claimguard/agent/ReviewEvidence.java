package com.claimguard.agent;

import com.claimguard.domain.Action;
import com.claimguard.domain.Claim;
import com.claimguard.domain.PolicyHit;
import com.claimguard.domain.ReviewRecommendation;
import com.claimguard.domain.RuleEvaluation;
import com.claimguard.domain.Severity;
import com.claimguard.policy.PolicyStore;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** One instance per Agent execution. No cross-thread or cross-claim citation cache. */
final class ReviewEvidence {
    static final String KEY = "claimguard.review.evidence";
    private static final Pattern REFERENCE = Pattern.compile("(?i)POL-[A-Z0-9]+(?:-[A-Z0-9]+)+");
    private final Set<String> applicable = new HashSet<>();
    private final Set<String> supplied = ConcurrentHashMap.newKeySet();
    private final List<String> excerpts = new ArrayList<>();

    ReviewEvidence(Claim claim, RuleEvaluation rules, PolicyStore store) {
        var categories = new HashSet<String>();
        claim.items().forEach(i -> categories.add(i.category().value()));
        var params = store.get("POL-RCPT-001").rule().params();
        excerpts.add("Java 票据预检（required 为制度要求，provided 仅表示已填票号）：" +
                com.claimguard.support.JsonSupport.canonicalJson(claim.items().stream()
                        .map(i -> com.claimguard.rules.RuleEngine.checkReceipt(i, params)).toList()));
        for (var policy : store.policies()) {
            boolean specific = switch (policy.category()) {
                case "general", "approval", "receipt", "duplicate", "safety" -> false;
                default -> true;
            };
            if (specific && !categories.contains(policy.category())) continue;
            if (policy.rule() != null && policy.rule().params().get("categories") instanceof List<?> allowed) {
                if (Collections.disjoint(allowed, categories)) continue;
                specific = true;
            }
            applicable.add(policy.id());
            if (specific || rules.policyIds().contains(policy.id()) || policy.category().equals("receipt")
                    || policy.id().equals("POL-GEN-001")) {
                supplied.add(policy.id());
                excerpts.add(policy.id() + " " + policy.text());
            }
        }
    }

    String prompt() {
        return String.join("\n", excerpts);
    }

    List<PolicyHit> select(List<PolicyHit> ranked) {
        var hits = ranked.stream().filter(h -> applicable.contains(h.policyId())).limit(3).toList();
        hits.forEach(h -> supplied.add(h.policyId()));
        return hits;
    }

    ReviewRecommendation validate(AgentResponseParser.ParsedAgentRecommendation parsed) {
        var model = parsed.recommendation();
        var cited = new LinkedHashSet<>(model.policyIds());
        var references = REFERENCE.matcher(model.rationale());
        while (references.find()) cited.add(references.group());
        boolean invalid = !parsed.invalidPolicyIds().isEmpty() || !supplied.containsAll(cited);
        boolean inconsistent = model.suggestedAction() == Action.AUTO_APPROVE
                && (model.riskLevel() == Severity.HIGH || model.riskLevel() == Severity.CRITICAL);
        if (!invalid && !inconsistent) {
            // Only semantic findings require generative prose. Numeric facts come from the rule engine.
            if (!model.findings().isEmpty()) return model;
            return new ReviewRecommendation(model.suggestedAction(), model.confidence(), model.riskLevel(),
                    model.findings(), model.missingInfo(), List.copyOf(cited), "", model.requiresHuman());
        }
        String warning = invalid
                ? "模型引用了本单不适用、未提供或不存在的制度，已隔离该建议，请人工核对原始材料。"
                : "模型建议通过但同时判定高风险，已转人工核对。";
        return new ReviewRecommendation(model.suggestedAction(), model.confidence(), model.riskLevel(),
                List.of(), List.of(), List.of(), warning, true);
    }
}
