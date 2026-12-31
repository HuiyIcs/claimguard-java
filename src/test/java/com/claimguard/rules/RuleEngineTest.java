package com.claimguard.rules;

import com.claimguard.domain.Action;
import com.claimguard.domain.Category;
import com.claimguard.domain.Claim;
import com.claimguard.domain.ClaimItem;
import com.claimguard.domain.RuleEvaluation;
import com.claimguard.policy.PolicyStore;
import com.claimguard.support.TestData;
import com.claimguard.support.TestData.LabeledClaim;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleEngineTest {

    private static RuleEngine engine;
    private static List<Claim> history;

    @BeforeAll
    static void setUp() {
        engine = new RuleEngine(PolicyStore.loadDefault());
        history = TestData.historyClaims();
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "仅供北京办公室使用,办公椅垫，全部配发至广州办公室,true",
            "专供华东团队,用品发放给华南团队,true",
            "仅限于西湖门店,寄送到滨江门店,true",
            "仅供北京办公室使用,办公椅垫，全部配发至北京办公室,false",
            "专供研发团队,用品未发放给采购团队,false",
            "不仅供北京办公室使用,配发至广州办公室,false",
            "仅供研发团队,配送至上海办公室,false",
            "用于日常办公,配发至广州办公室,false"
    })
    void onlyExplicitConflictingRecipientsRequireReview(String purpose, String description, boolean conflict) {
        var base = TestData.labeledClaim("CLM-0003");
        var item = new ClaimItem("01", Category.OFFICE_SUPPLY, new BigDecimal("120"), "CNY",
                base.submittedDate(), "文具店", description, "SCOPE-01", null, null, purpose, null, null);
        var claim = new Claim(base.claimId(), base.employeeId(), base.department(), base.submittedDate(),
                List.of(item), "");
        var rules = engine.evaluate(claim);
        assertEquals(conflict ? Set.of("recipient_scope_mismatch") : Set.of(), rules.issueCodes());
        var confirmation = new com.claimguard.domain.ReviewRecommendation(
                Action.AUTO_APPROVE, 0.99, com.claimguard.domain.Severity.LOW);
        assertEquals(conflict ? Action.HUMAN_REVIEW : Action.AUTO_APPROVE,
                new GuardrailEngine().decide(rules, confirmation, claim).action());
    }

    static List<LabeledClaim> labeledClaims() {
        return TestData.labeledClaims();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("labeledClaims")
    void sampleClaimsMatchLabels(LabeledClaim labeled) {
        RuleEvaluation evaluation = engine.evaluate(labeled.claim(), history);
        assertEquals(
                labeled.expectedRoute(),
                evaluation.routeHint(),
                () -> labeled.claim().claimId() + " expected route " + labeled.expectedRoute()
                        + " but got " + evaluation.routeHint() + "; findings=" + evaluation.issueCodes()
        );
        assertEquals(
                Set.copyOf(labeled.expectedIssueCodes()),
                evaluation.issueCodes(),
                () -> labeled.claim().claimId() + " issue set mismatch"
        );
    }

    @Test
    void ruleEngineIsDeterministic() {
        Claim claim = TestData.labeledClaim("CLM-0001");
        RuleEvaluation first = engine.evaluate(claim, history);
        RuleEvaluation second = engine.evaluate(claim, history);
        assertEquals(first, second);
    }

    @Test
    void receiptRequiredAtExactlyOneHundred() {
        Claim claim = claim("CLM-BOUNDARY-RECEIPT", "100", null);
        RuleEvaluation result = engine.evaluate(claim);
        assertEquals(Action.NEEDS_INFO, result.routeHint());
        assertTrue(result.issueCodes().contains("missing_receipt"));
    }

    @Test
    void mealLimitBoundary() {
        Claim atLimit = claim("CLM-BOUNDARY-MEAL", "200", "RCP-OK", 2);
        assertEquals(Action.AUTO_APPROVE, engine.evaluate(atLimit).routeHint());

        Claim over = claim("CLM-BOUNDARY-MEAL-2", "200.01", "RCP-OVER", 2);
        RuleEvaluation result = engine.evaluate(over);
        assertEquals(Action.HUMAN_REVIEW, result.routeHint());
        assertTrue(result.issueCodes().contains("per_unit_over_limit"));
    }

    @Test
    void totalApprovalBoundary() {
        Claim atLimit = transportClaim("CLM-BOUNDARY-TOTAL", "3000");
        assertEquals(Action.AUTO_APPROVE, engine.evaluate(atLimit).routeHint());

        Claim over = transportClaim("CLM-BOUNDARY-TOTAL-2", "3000.01");
        RuleEvaluation result = engine.evaluate(over);
        assertEquals(Action.HUMAN_REVIEW, result.routeHint());
        assertTrue(result.issueCodes().contains("total_over_auto_limit"));
    }

    @Test
    void lateSubmissionBoundary() {
        Claim atLimit = lateClaim("CLM-BOUNDARY-DATE", LocalDate.of(2026, 7, 31));
        assertEquals(Action.AUTO_APPROVE, engine.evaluate(atLimit).routeHint());

        Claim over = lateClaim("CLM-BOUNDARY-DATE-2", LocalDate.of(2026, 8, 1));
        RuleEvaluation result = engine.evaluate(over);
        assertEquals(Action.HUMAN_REVIEW, result.routeHint());
        assertTrue(result.issueCodes().contains("late_submission"));
    }

    @Test
    void personalRejectOutranksMissingReceipt() {
        Claim claim = new Claim(
                "CLM-REJECT",
                "EMP-TEST",
                "研发部",
                LocalDate.of(2026, 7, 2),
                List.of(item("1", Category.PERSONAL, "300", null, null)),
                ""
        );
        RuleEvaluation result = engine.evaluate(claim);
        assertEquals(Action.REJECT, result.routeHint());
        assertTrue(result.issueCodes().containsAll(Set.of("personal_expense", "missing_receipt")));
    }

    private static ClaimItem item(String id, Category category, String amount, String receipt, Integer attendees) {
        return new ClaimItem(
                id,
                category,
                new BigDecimal(amount),
                "CNY",
                LocalDate.of(2026, 7, 1),
                "测试商户",
                "测试项目",
                receipt,
                attendees,
                null,
                null,
                null,
                null
        );
    }

    private static Claim claim(String claimId, String amount, String receipt) {
        return claim(claimId, amount, receipt, null);
    }

    private static Claim claim(String claimId, String amount, String receipt, Integer attendees) {
        return new Claim(
                claimId,
                "EMP-TEST",
                "研发部",
                LocalDate.of(2026, 7, 2),
                List.of(item("1", Category.MEAL, amount, receipt, attendees)),
                ""
        );
    }

    private static Claim transportClaim(String claimId, String amount) {
        return new Claim(
                claimId,
                "EMP-TEST",
                "研发部",
                LocalDate.of(2026, 7, 2),
                List.of(new ClaimItem(
                        "1",
                        Category.TRANSPORT,
                        new BigDecimal(amount),
                        "CNY",
                        LocalDate.of(2026, 7, 1),
                        "测试铁路",
                        "测试项目",
                        "RCP-TOTAL",
                        null,
                        null,
                        null,
                        null,
                        "economy"
                )),
                ""
        );
    }

    private static Claim lateClaim(String claimId, LocalDate submittedDate) {
        return new Claim(
                claimId,
                "EMP-TEST",
                "研发部",
                submittedDate,
                List.of(item("1", Category.MEAL, "80", null, 1)),
                ""
        );
    }
}
