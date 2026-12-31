package com.claimguard.rules;

import com.claimguard.domain.Action;
import com.claimguard.domain.Claim;
import com.claimguard.domain.ClaimStatus;
import com.claimguard.domain.DecisionSource;
import com.claimguard.domain.Finding;
import com.claimguard.domain.ReviewRecommendation;
import com.claimguard.domain.RouteDecision;
import com.claimguard.domain.RuleEvaluation;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Combine deterministic findings with an optional LLM recommendation.
 *
 * <p>The LLM can request more review, but it cannot lower the deterministic
 * route. A model-only rejection is treated as a human-review request: only
 * deterministic hard rules may reject a claim automatically.</p>
 */
public final class GuardrailEngine {

    private final double confidenceThreshold;
    private final boolean requireModelForAuto;

    public GuardrailEngine() {
        this(0.8, false);
    }

    public GuardrailEngine(double confidenceThreshold, boolean requireModelForAuto) {
        if (!Double.isFinite(confidenceThreshold) || confidenceThreshold < 0 || confidenceThreshold > 1) {
            throw new IllegalArgumentException("confidenceThreshold must be in [0, 1]");
        }
        this.confidenceThreshold = confidenceThreshold;
        this.requireModelForAuto = requireModelForAuto;
    }

    public RouteDecision decide(RuleEvaluation ruleEvaluation, ReviewRecommendation recommendation) {
        return decide(ruleEvaluation, recommendation, null);
    }

    public RouteDecision decide(RuleEvaluation ruleEvaluation, ReviewRecommendation recommendation, Claim claim) {
        if (claim != null && !claim.claimId().equals(ruleEvaluation.claimId())) {
            throw new IllegalArgumentException("claim and rules must refer to the same application");
        }
        var materials = MaterialRequests.collect(ruleEvaluation, claim, recommendation);
        Action action = ruleEvaluation.routeHint();
        DecisionSource source = DecisionSource.RULES_ONLY;
        List<String> reasons = new ArrayList<>();

        if (recommendation == null) {
            if (requireModelForAuto && action == Action.AUTO_APPROVE) {
                action = Action.HUMAN_REVIEW;
                source = DecisionSource.FALLBACK_HUMAN;
                reasons.add("缺少模型复核结果，自动通过降级为人工复核");
            } else {
                reasons.add("仅根据确定性规则判定");
            }
        } else {
            Action modelAction = recommendation.suggestedAction();

            if (modelAction == Action.AUTO_APPROVE && action == Action.AUTO_APPROVE
                    && recommendation.missingInfo().stream().anyMatch(value -> !value.isBlank())) {
                action = Action.HUMAN_REVIEW;
                source = DecisionSource.FALLBACK_HUMAN;
                reasons.add("模型建议通过但同时列出了缺失材料，转人工复核");
            }
            if (recommendation.requiresHuman()) {
                Action newAction = Action.mostConservative(action, Action.HUMAN_REVIEW);
                if (newAction != action) {
                    action = newAction;
                    source = DecisionSource.MODEL_ESCALATED;
                    reasons.add("模型显式要求人工复核");
                }
            }

            switch (modelAction) {
                case REJECT -> {
                    if (action == Action.REJECT) {
                        reasons.add("模型建议驳回，且确定性规则已命中硬驳回条件");
                    } else {
                        Action newAction = Action.mostConservative(action, Action.HUMAN_REVIEW);
                        if (newAction != action) {
                            action = newAction;
                            source = DecisionSource.MODEL_ESCALATED;
                        }
                        reasons.add("模型建议驳回但缺少硬规则支持，转人工复核");
                    }
                }
                case HUMAN_REVIEW -> {
                    Action newAction = Action.mostConservative(action, Action.HUMAN_REVIEW);
                    if (newAction != action) {
                        action = newAction;
                        source = DecisionSource.MODEL_ESCALATED;
                        reasons.add("模型要求人工复核");
                    } else if (ruleEvaluation.routeHint() == Action.HUMAN_REVIEW) {
                        reasons.add("模型与规则均要求人工复核");
                    }
                }
                case NEEDS_INFO -> {
                    Action newAction = Action.mostConservative(action, Action.NEEDS_INFO);
                    if (newAction != action) {
                        action = newAction;
                        source = DecisionSource.MODEL_ESCALATED;
                        reasons.add("模型认为需要补充材料");
                    } else if (action == Action.NEEDS_INFO) {
                        reasons.add("模型与规则均认为需要补充材料");
                    } else if (action == Action.HUMAN_REVIEW) {
                        reasons.add("人工复核优先于补充材料");
                    }
                }
                case AUTO_APPROVE -> {
                    if (action == Action.AUTO_APPROVE) {
                        if (recommendation.confidence() < confidenceThreshold) {
                            action = Action.HUMAN_REVIEW;
                            source = DecisionSource.FALLBACK_HUMAN;
                            reasons.add("模型建议自动通过但置信度 "
                                    + String.format("%.2f", recommendation.confidence())
                                    + " 低于阈值 "
                                    + String.format("%.2f", confidenceThreshold)
                                    + "，转人工复核");
                        } else {
                            source = DecisionSource.MODEL_CONFIRMED;
                            reasons.add("模型高置信度确认自动通过，且规则均通过");
                        }
                    } else if (ruleEvaluation.routeHint() != Action.AUTO_APPROVE) {
                        reasons.add("模型建议自动通过，但规则要求更保守的处理");
                    }
                }
            }
            if (recommendation.rationale() != null && !recommendation.rationale().isBlank()) {
                reasons.add("模型说明：" + recommendation.rationale());
            }
        }

        if (action == Action.NEEDS_INFO && materials.isEmpty()) {
            action = Action.HUMAN_REVIEW;
            source = DecisionSource.FALLBACK_HUMAN;
            reasons.add(0, "未得到可核实的补件项目，转人工复核");
        }
        List<Finding> findings = new ArrayList<>(ruleEvaluation.findings());
        if (recommendation != null) {
            findings.addAll(recommendation.findings());
        }
        Set<String> policyIds = new LinkedHashSet<>(ruleEvaluation.policyIds());
        findings.stream().flatMap(finding -> finding.policyIds().stream()).forEach(policyIds::add);
        if (recommendation != null) {
            policyIds.addAll(recommendation.policyIds());
        }

        return new RouteDecision(
                ruleEvaluation.claimId(),
                action,
                ClaimStatus.statusFor(action),
                findings,
                policyIds.stream().sorted().toList(),
                action == Action.HUMAN_REVIEW,
                String.join("；", reasons),
                source,
                recommendation == null ? null : recommendation.suggestedAction(),
                recommendation == null ? null : recommendation.confidence(),
                ruleEvaluation.totalAmount(),
                materials
        );
    }

    public RouteDecision decide(RuleEvaluation ruleEvaluation) {
        return decide(ruleEvaluation, null);
    }
}
