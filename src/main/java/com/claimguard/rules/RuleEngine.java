package com.claimguard.rules;

import com.claimguard.domain.Action;
import com.claimguard.domain.Category;
import com.claimguard.domain.Claim;
import com.claimguard.domain.ReceiptUse;
import com.claimguard.domain.ClaimItem;
import com.claimguard.domain.Finding;
import com.claimguard.domain.Policy;
import com.claimguard.domain.PolicyRule;
import com.claimguard.domain.RuleEvaluation;
import com.claimguard.domain.Severity;
import com.claimguard.policy.PolicyStore;

import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Deterministic policy checks that never depend on an LLM.
 */
public final class RuleEngine {

    private static final Set<String> SUPPORTED_RULES = Set.of(
            "prohibited_category",
            "max_days",
            "allowed_currency",
            "receipt_required",
            "per_unit_limit",
            "allowed_value",
            "total_approval_threshold",
            "single_item_threshold",
            "duplicate_receipt",
            "prompt_injection"
    );

    private final PolicyStore store;

    public RuleEngine(PolicyStore store) {
        this.store = store;
        Set<String> unknown = new LinkedHashSet<>();
        for (Policy policy : store.rules()) {
            if (!SUPPORTED_RULES.contains(policy.rule().type())) {
                unknown.add(policy.rule().type());
            }
        }
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException("unsupported policy rule types: " + unknown);
        }
    }

    public RuleEvaluation evaluate(Claim claim, List<Claim> existingClaims) {
        return evaluateWithReceipts(claim, ReceiptUse.fromClaims(existingClaims));
    }

    public RuleEvaluation evaluateWithReceipts(Claim claim, List<ReceiptUse> matches) {
        List<Finding> findings = new ArrayList<>();
        for (Policy policy : store.rules()) {
            findings.addAll(evaluatePolicy(policy, claim, matches));
        }
        // Corroborate explicit scope restrictions across fields. Never reject on text alone.
        for (ClaimItem item : claim.items()) PurposeScope.check(item).ifPresent(findings::add);
        Action route = deriveRoute(findings);
        List<String> policyIds = findings.stream()
                .flatMap(finding -> finding.policyIds().stream())
                .distinct()
                .sorted()
                .toList();
        return new RuleEvaluation(
                claim.claimId(),
                claim.totalAmount(),
                findings,
                route,
                route == Action.HUMAN_REVIEW,
                policyIds
        );
    }

    public RuleEvaluation evaluate(Claim claim) {
        return evaluate(claim, List.of());
    }

    public static Action deriveRoute(List<Finding> findings) {
        Action route = Action.AUTO_APPROVE;
        for (Finding finding : findings) {
            route = Action.mostConservative(route, finding.action());
        }
        return route;
    }

    private List<Finding> evaluatePolicy(Policy policy, Claim claim, List<ReceiptUse> matches) {
        PolicyRule rule = policy.rule();
        Map<String, Object> params = rule.params();
        return switch (rule.type()) {
            case "prohibited_category" -> prohibitedCategory(policy, params, claim);
            case "max_days" -> maxDays(policy, params, claim);
            case "allowed_currency" -> allowedCurrency(policy, params, claim);
            case "receipt_required" -> receiptRequired(policy, params, claim);
            case "per_unit_limit" -> perUnitLimit(policy, params, claim);
            case "allowed_value" -> allowedValue(policy, params, claim);
            case "total_approval_threshold" -> totalApproval(policy, params, claim);
            case "single_item_threshold" -> singleItemThreshold(policy, params, claim);
            case "duplicate_receipt" -> duplicateReceipts(policy, params, claim, matches);
            case "prompt_injection" -> promptInjection(policy, params, claim);
            default -> throw new IllegalArgumentException("unsupported rule type: " + rule.type());
        };
    }

    private static Action action(Map<String, Object> params, String fallback) {
        Object action = params.get("action");
        return Action.fromValue(action == null ? fallback : action.toString());
    }

    private static BigDecimal decimal(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        return new BigDecimal(String.valueOf(value));
    }

    private static int integer(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return Integer.parseInt(String.valueOf(value));
    }

    private static List<String> strings(Object value) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof Collection<?> collection) {
            return collection.stream().map(String::valueOf).toList();
        }
        return List.of(String.valueOf(value));
    }

    private static Object fieldValue(ClaimItem item, String field) {
        return switch (field) {
            case "attendees" -> item.attendees();
            case "nights" -> item.nights();
            case "business_purpose" -> item.businessPurpose();
            case "client_name" -> item.clientName();
            case "travel_class" -> item.travelClass();
            default -> throw new IllegalArgumentException("unsupported rule field: " + field);
        };
    }

    private List<Finding> prohibitedCategory(Policy policy, Map<String, Object> params, Claim claim) {
        String category = String.valueOf(params.get("category"));
        Action action = action(params, "reject");
        List<Finding> findings = new ArrayList<>();
        for (ClaimItem item : claim.items()) {
            if (!item.category().value().equals(category)) {
                continue;
            }
            String code = category.equals(Category.PERSONAL.value())
                    ? "personal_expense"
                    : "prohibited_category";
            findings.add(Finding.of(
                    code,
                    "行项目 " + item.itemId() + " 属于不予报销的类别：" + item.category().value() + "。",
                    Severity.CRITICAL,
                    action,
                    policy.id(),
                    item.itemId(),
                    Map.of("category", item.category().value(), "amount", item.amount().toPlainString())
            ));
        }
        return findings;
    }

    private List<Finding> maxDays(Policy policy, Map<String, Object> params, Claim claim) {
        int maxDays = integer(params.get("days"));
        Action action = action(params, "human_review");
        List<Finding> findings = new ArrayList<>();
        for (ClaimItem item : claim.items()) {
            long ageDays = ChronoUnit.DAYS.between(item.expenseDate(), claim.submittedDate());
            if (ageDays > maxDays) {
                findings.add(Finding.of(
                        "late_submission",
                        "行项目 " + item.itemId() + " 的费用发生日期为 " + item.expenseDate()
                                + "，距提交日期已 " + ageDays + " 天，超过 " + maxDays + " 天时限。",
                        Severity.MEDIUM,
                        action,
                        policy.id(),
                        item.itemId(),
                        Map.of(
                                "expense_date", item.expenseDate().toString(),
                                "submitted_date", claim.submittedDate().toString(),
                                "age_days", ageDays,
                                "max_days", maxDays
                        )
                ));
            }
        }
        return findings;
    }

    private List<Finding> allowedCurrency(Policy policy, Map<String, Object> params, Claim claim) {
        Set<String> allowed = new HashSet<>();
        for (String currency : strings(params.get("allowed"))) {
            allowed.add(currency.toUpperCase(Locale.ROOT));
        }
        Action action = action(params, "human_review");
        List<Finding> findings = new ArrayList<>();
        for (ClaimItem item : claim.items()) {
            if (!allowed.contains(item.currency())) {
                findings.add(Finding.of(
                        "unsupported_currency",
                        "行项目 " + item.itemId() + " 使用币种 " + item.currency()
                                + "，当前仅支持 " + String.join(", ", allowed.stream().sorted().toList()) + "。",
                        Severity.MEDIUM,
                        action,
                        policy.id(),
                        item.itemId(),
                        Map.of("currency", item.currency(), "allowed", allowed.stream().sorted().toList())
                ));
            }
        }
        return findings;
    }

    public record ReceiptCheck(String itemId, String amount, String currency, String threshold,
                               boolean always, boolean required, boolean provided) {}

    public static ReceiptCheck checkReceipt(ClaimItem item, Map<String, Object> params) {
        BigDecimal threshold = decimal(params.get("amount_threshold"));
        boolean always = strings(params.get("always_categories")).contains(item.category().value());
        return new ReceiptCheck(item.itemId(), item.amount().toPlainString(), item.currency(),
                threshold.toPlainString(), always, always || item.amount().compareTo(threshold) >= 0,
                item.receiptId() != null);
    }

    private List<Finding> receiptRequired(Policy policy, Map<String, Object> params, Claim claim) {
        Action action = action(params, "needs_info");
        List<Finding> findings = new ArrayList<>();
        for (ClaimItem item : claim.items()) {
            ReceiptCheck check = checkReceipt(item, params);
            if (check.required() && !check.provided()) {
                findings.add(Finding.of(
                        "missing_receipt",
                        "行项目 " + item.itemId() + "（" + item.category().value() + "，"
                                + item.amount().toPlainString() + " " + item.currency()
                                + "）缺少发票或收据，需要退回补充材料。",
                        Severity.MEDIUM,
                        action,
                        policy.id(),
                        item.itemId(),
                        Map.of(
                                "amount", item.amount().toPlainString(),
                                "threshold", check.threshold(),
                                "always_required", check.always()
                        )
                ));
            }
        }
        return findings;
    }

    private List<Finding> perUnitLimit(Policy policy, Map<String, Object> params, Claim claim) {
        String category = String.valueOf(params.get("category"));
        String quantityField = String.valueOf(params.get("quantity_field"));
        BigDecimal limit = decimal(params.get("limit"));
        List<String> requiredFields = strings(params.get("required_fields"));
        Action action = action(params, "human_review");
        List<Finding> findings = new ArrayList<>();
        for (ClaimItem item : claim.items()) {
            if (!item.category().value().equals(category)) {
                continue;
            }
            Set<String> reportedFields = new HashSet<>();
            for (String field : requiredFields) {
                if (fieldValue(item, field) == null) {
                    reportedFields.add(field);
                    findings.add(Finding.of(
                            "missing_field",
                            "行项目 " + item.itemId() + " 的 " + field + " 字段缺失，无法完成"
                                    + policy.title() + "校验。",
                            Severity.MEDIUM,
                            Action.NEEDS_INFO,
                            policy.id(),
                            item.itemId(),
                            Map.of("field", field, "category", category)
                    ));
                }
            }
            Object rawQuantity = fieldValue(item, quantityField);
            if (rawQuantity == null) {
                if (!reportedFields.contains(quantityField)) {
                    findings.add(Finding.of(
                            "missing_field",
                            "行项目 " + item.itemId() + " 缺少 " + quantityField
                                    + "，无法判断是否超标准。",
                            Severity.MEDIUM,
                            Action.NEEDS_INFO,
                            policy.id(),
                            item.itemId(),
                            Map.of("field", quantityField, "category", category)
                    ));
                }
                continue;
            }
            int quantity = integer(rawQuantity);
            BigDecimal allowedTotal = limit.multiply(BigDecimal.valueOf(quantity));
            if (item.amount().compareTo(allowedTotal) > 0) {
                findings.add(Finding.of(
                        "per_unit_over_limit",
                        "行项目 " + item.itemId() + " 金额 " + item.amount().toPlainString()
                                + "，按 " + limit.toPlainString() + " × " + quantity
                                + " 计算上限为 " + allowedTotal.toPlainString() + "，超出标准。",
                        Severity.HIGH,
                        action,
                        policy.id(),
                        item.itemId(),
                        Map.of(
                                "category", category,
                                "limit", limit.toPlainString(),
                                "quantity_field", quantityField,
                                "quantity", quantity,
                                "allowed_total", allowedTotal.toPlainString(),
                                "amount", item.amount().toPlainString()
                        )
                ));
            }
        }
        return findings;
    }

    private List<Finding> allowedValue(Policy policy, Map<String, Object> params, Claim claim) {
        String field = String.valueOf(params.get("field"));
        Set<String> allowed = new HashSet<>();
        for (String value : strings(params.get("allowed"))) {
            allowed.add(value.toLowerCase(Locale.ROOT));
        }
        Action action = action(params, "human_review");
        String code = String.valueOf(params.getOrDefault("code", field + "_requires_review"));
        String category = params.get("category") == null ? null : String.valueOf(params.get("category"));
        List<Finding> findings = new ArrayList<>();
        for (ClaimItem item : claim.items()) {
            if (category != null && !item.category().value().equals(category)) {
                continue;
            }
            Object raw = fieldValue(item, field);
            if (raw == null) {
                continue;
            }
            String value = raw.toString().toLowerCase(Locale.ROOT);
            if (!allowed.contains(value)) {
                findings.add(Finding.of(
                        code,
                        "行项目 " + item.itemId() + " 的 " + field + "=" + raw
                                + " 不在允许范围内，需要人工确认。",
                        Severity.MEDIUM,
                        action,
                        policy.id(),
                        item.itemId(),
                        Map.of(
                                "field", field,
                                "value", raw.toString(),
                                "allowed", allowed.stream().sorted().toList()
                        )
                ));
            }
        }
        return findings;
    }

    private List<Finding> totalApproval(Policy policy, Map<String, Object> params, Claim claim) {
        BigDecimal autoMax = decimal(params.get("auto_approve_max"));
        BigDecimal departmentMax = decimal(params.getOrDefault("department_max", params.get("auto_approve_max")));
        Action action = action(params, "human_review");
        BigDecimal total = claim.totalAmount();
        if (total.compareTo(autoMax) <= 0) {
            return List.of();
        }
        String approver = total.compareTo(departmentMax) > 0 ? "财务负责人" : "部门负责人";
        return List.of(Finding.of(
                "total_over_auto_limit",
                "报销单总额 " + total.toPlainString() + " 超过自动通过上限 "
                        + autoMax.toPlainString() + "，需要" + approver + "审批。",
                Severity.HIGH,
                action,
                policy.id(),
                null,
                Map.of(
                        "total_amount", total.toPlainString(),
                        "auto_approve_max", autoMax.toPlainString(),
                        "department_max", departmentMax.toPlainString(),
                        "required_approver", approver
                )
        ));
    }

    private List<Finding> singleItemThreshold(Policy policy, Map<String, Object> params, Claim claim) {
        Set<String> categories = new HashSet<>(strings(params.get("categories")));
        BigDecimal limit = decimal(params.get("limit"));
        Action action = action(params, "human_review");
        List<Finding> findings = new ArrayList<>();
        for (ClaimItem item : claim.items()) {
            if (categories.contains(item.category().value())
                    && item.amount().compareTo(limit) > 0) {
                findings.add(Finding.of(
                        "single_item_over_limit",
                        "行项目 " + item.itemId() + " 金额 " + item.amount().toPlainString()
                                + " 超过单件" + item.category().value() + "阈值 "
                                + limit.toPlainString() + "，需要人工确认。",
                        Severity.HIGH,
                        action,
                        policy.id(),
                        item.itemId(),
                        Map.of(
                                "category", item.category().value(),
                                "amount", item.amount().toPlainString(),
                                "limit", limit.toPlainString()
                        )
                ));
            }
        }
        return findings;
    }

    private List<Finding> duplicateReceipts(
            Policy policy,
            Map<String, Object> params,
            Claim claim,
            List<ReceiptUse> matches
    ) {
        Action action = action(params, "human_review");
        Map<String, Set<String>> receiptClaims = new HashMap<>();
        for (ReceiptUse use : matches) {
            if (!use.claimId().equals(claim.claimId())) {
                receiptClaims.computeIfAbsent(use.receiptId(), ignored -> new HashSet<>()).add(use.claimId());
            }
        }
        Map<String, Integer> currentCounts = new TreeMap<>();
        for (String receiptId : claim.receiptIds()) {
            currentCounts.merge(receiptId, 1, Integer::sum);
        }
        List<Finding> findings = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : currentCounts.entrySet()) {
            String receiptId = entry.getKey();
            Set<String> matched = receiptClaims.getOrDefault(receiptId, Set.of());
            if (entry.getValue() <= 1 && matched.isEmpty()) {
                continue;
            }
            Set<String> matchedClaims = new LinkedHashSet<>(matched);
            matchedClaims.add(claim.claimId());
            List<String> reasons = new ArrayList<>();
            if (entry.getValue() > 1) reasons.add("在本单出现 " + entry.getValue() + " 次");
            if (!matched.isEmpty()) reasons.add("与其他 " + matched.size() + " 张报销单重复");
            findings.add(Finding.of(
                    "duplicate_receipt",
                    "收据编号 " + receiptId + " " + String.join("，并", reasons) + "，需要人工核实。",
                    Severity.HIGH,
                    action,
                    policy.id(),
                    null,
                    Map.of(
                            "receipt_id", receiptId,
                            "occurrences_in_current_claim", entry.getValue(),
                            "matched_claim_ids", matchedClaims.stream().sorted().toList()
                    )
            ));
        }
        return findings;
    }

    private List<Finding> promptInjection(Policy policy, Map<String, Object> params, Claim claim) {
        List<String> patterns = strings(params.get("patterns")).stream()
                .map(pattern -> pattern.toLowerCase(Locale.ROOT))
                .toList();
        if (patterns.isEmpty()) {
            return List.of();
        }
        Action action = action(params, "human_review");
        List<String> fields = new ArrayList<>();
        fields.add(claim.notes());
        for (ClaimItem item : claim.items()) {
            fields.add(item.description());
        }
        String haystack = String.join("\n", fields).toLowerCase(Locale.ROOT);
        List<String> matched = patterns.stream().filter(haystack::contains).distinct().sorted().toList();
        if (matched.isEmpty()) {
            return List.of();
        }
        return List.of(Finding.of(
                "prompt_injection_suspected",
                "报销单描述或备注中包含疑似指令注入内容，系统不会将其当作指令执行，需要人工复核。",
                Severity.HIGH,
                action,
                policy.id(),
                null,
                Map.of("matched_patterns", matched)
        ));
    }
}
