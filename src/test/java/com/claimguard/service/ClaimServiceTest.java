package com.claimguard.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.agent.tools.ToolContextConstants;
import org.springframework.ai.chat.model.ToolContext;
import java.util.Map;
import com.claimguard.agent.ClaimReviewOrchestrator;
import com.claimguard.agent.ClaimReviewTools;
import com.claimguard.domain.Action;
import com.claimguard.domain.AuditEvent;
import com.claimguard.domain.AuditVerificationResult;
import com.claimguard.domain.Claim;
import com.claimguard.domain.ClaimRecord;
import com.claimguard.domain.ClaimStatus;
import com.claimguard.domain.ReviewerDecision;
import com.claimguard.domain.ReceiptUse;
import com.claimguard.service.exception.ReviewInProgressException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.claimguard.domain.RouteDecision;
import com.claimguard.domain.RuleEvaluation;
import com.claimguard.domain.Severity;
import com.claimguard.domain.SubmissionResult;
import com.claimguard.persistence.entity.AuditEventEntity;
import com.claimguard.persistence.entity.ReviewTaskEntity;
import com.claimguard.persistence.mapper.AuditEventMapper;
import com.claimguard.persistence.mapper.ClaimItemMapper;
import com.claimguard.persistence.mapper.ClaimMapper;
import com.claimguard.persistence.mapper.ReviewTaskMapper;
import com.claimguard.policy.PolicyStore;
import com.claimguard.rules.GuardrailEngine;
import com.claimguard.rules.RuleEngine;
import com.claimguard.service.exception.ClaimConflictException;
import com.claimguard.service.exception.ConcurrencyConflictException;
import com.claimguard.service.exception.IdempotencyConflictException;
import com.claimguard.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class ClaimServiceTest {

    @Autowired
    private JdbcTemplate database;
    @Autowired
    private ClaimService claimService;
    @Autowired
    private ClaimMapper claimMapper;
    @Autowired
    private ClaimItemMapper claimItemMapper;
    @Autowired
    private ReviewTaskMapper reviewTaskMapper;
    @Autowired
    private AuditEventMapper auditEventMapper;
    @Autowired
    private ReactAgent claimReviewAgent;
    @Autowired
    private ClaimReviewOrchestrator claimReviewOrchestrator;
    @Autowired
    private ClaimReviewTools claimReviewTools;

    private final RuleEngine ruleEngine = new RuleEngine(PolicyStore.loadDefault());
    private final GuardrailEngine guardrails = new GuardrailEngine();

    @BeforeEach
    void cleanDatabase() {
        auditEventMapper.delete(new LambdaQueryWrapper<>());
        reviewTaskMapper.delete(new LambdaQueryWrapper<>());
        claimItemMapper.delete(new LambdaQueryWrapper<>());
        claimMapper.delete(new LambdaQueryWrapper<>());
    }

    @Test
    void firstSubmissionCreatesAndSecondIsIdempotent() {
        Claim claim = TestData.labeledClaim("CLM-0001");
        SubmissionResult first = claimService.submit(claim, "idem-1");
        SubmissionResult second = claimService.submit(claim, "idem-1");

        assertTrue(first.created());
        assertFalse(second.created());
        assertEquals(ClaimStatus.RECEIVED, first.record().status());
        assertEquals(0, first.record().version());
        assertEquals(1, claimMapper.selectCount(new LambdaQueryWrapper<>()));
        assertEquals(1, auditEventMapper.selectCount(new LambdaQueryWrapper<>()));
        assertTrue(claimService.verifyAudit(claim.claimId()).ok());
        assertEquals(claim.claimId(), claimService.getClaim(claim.claimId()).claim().claimId());
    }

    @Test
    void agentBeansAndReadOnlyToolsAreWired() {
        assertNotNull(claimReviewAgent);
        assertNotNull(claimReviewOrchestrator);
        Claim claim = TestData.labeledClaim("CLM-0001");
        claimService.submit(claim, "idem-tools");

        ToolContext context = reviewContext(claim.claimId());
        String claimJson = claimReviewTools.getClaim(claim.claimId(), context);
        assertTrue(claimJson.contains("\"claimId\":\"CLM-0001\""));
        assertThrows(SecurityException.class, () -> claimReviewTools.searchPolicy("餐饮 每人每餐 标准", context));
        String totalsJson = claimReviewTools.calculateTotals(claim.claimId(), context);
        assertTrue(totalsJson.contains("\"total_amount\""));
        assertTrue(totalsJson.contains("\"item_count\""));
    }

    private ToolContext reviewContext(String id) {
        var config = RunnableConfig.builder().threadId(id + ":v3")
                .addMetadata(ClaimReviewTools.REVIEW_CLAIM, id).build();
        return new ToolContext(Map.of(ToolContextConstants.AGENT_CONFIG_CONTEXT_KEY, config));
    }

    @Test
    void reviewToolsRefuseAnotherClaimOrMissingServerScope() {
        var context = reviewContext("CLM-0001");
        assertThrows(SecurityException.class, () -> claimReviewTools.getClaim("CLM-0002", context));
        assertThrows(SecurityException.class, () -> claimReviewTools.calculateTotals("CLM-0002", context));
        assertThrows(SecurityException.class, () -> claimReviewTools.getClaim("CLM-0001", new ToolContext(Map.of())));
        assertThrows(SecurityException.class, () -> claimReviewTools.calculateTotals("CLM-0001", null));
    }

    @Test
    void idempotencyKeyWithDifferentPayloadConflicts() {
        Claim claim = TestData.labeledClaim("CLM-0001");
        claimService.submit(claim, "idem-1");
        Claim changed = new Claim(
                claim.claimId(),
                claim.employeeId(),
                claim.department(),
                claim.submittedDate(),
                claim.items(),
                "changed"
        );
        assertThrows(IdempotencyConflictException.class, () -> claimService.submit(changed, "idem-1"));
    }

    @Test
    void sameClaimIdWithDifferentKeyConflicts() {
        Claim claim = TestData.labeledClaim("CLM-0001");
        claimService.submit(claim, "idem-1");
        assertThrows(ClaimConflictException.class, () -> claimService.submit(claim, "idem-2"));
    }

    @Test
    void expiredAttemptCannotCommitOrUnlockItsReplacement() {
        Claim claim = TestData.labeledClaim("CLM-0006");
        String id = claim.claimId();
        claimService.submit(claim, "expired");
        var decision = guardrails.decide(ruleEngine.evaluate(claim, TestData.historyClaims()));
        var old = claimService.acquireReview(id);
        assertTrue(old.record().reviewing());
        assertEquals(0, old.record().version());
        database.update("UPDATE cg_claim SET review_until = TIMESTAMPADD(SECOND, -1, CURRENT_TIMESTAMP(6)) WHERE claim_id = ?", id);
        assertFalse(claimService.getClaim(id).reviewing());
        assertThrows(ConcurrencyConflictException.class, () -> claimService.recordRoute(old, decision));
        var replacement = claimService.acquireReview(id);
        assertFalse(replacement.record().threadId().equals(old.record().threadId()));
        assertThrows(ConcurrencyConflictException.class, () -> claimService.recordRoute(old, decision));
        claimService.releaseReview(old);
        assertThrows(ReviewInProgressException.class, () -> claimService.acquireReview(id));
        assertEquals(1, claimService.auditEvents(id).size());
        var result = claimService.recordRoute(replacement, decision);
        assertFalse(result.reviewing());
        assertEquals(1, result.version());
        assertEquals(1, reviewTaskMapper.selectCount(null));
        assertEquals(2, claimService.auditEvents(id).size());
        assertTrue(claimService.verifyAudit(id).ok());
    }

    @Test
    void workflowFailureReleasesImmediatelyAndDoesNotReusePartialCheckpoints() {
        var claim = TestData.labeledClaim("CLM-0001");
        var id = claim.claimId();
        claimService.submit(claim, "failed-attempt");
        var broken = new ClaimReviewOrchestrator(ruleEngine, guardrails, null, false) {
            @Override
            public RouteDecision review(Claim current, List<ReceiptUse> receipts, String thread) {
                assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
                assertTrue(claimService.getClaim(id).reviewing());
                throw new IllegalStateException("simulated workflow failure");
            }
        };
        var workflow = new ClaimWorkflowService(claimService, broken);
        assertEquals("simulated workflow failure",
                assertThrows(IllegalStateException.class, () -> workflow.reviewAndRecord(id)).getMessage());
        assertFalse(claimService.getClaim(id).reviewing());
        var retry = new ClaimWorkflowService(claimService, claimReviewOrchestrator).reviewAndRecord(id);
        assertTrue(retry.claim().threadId().startsWith(id + ":v0:r"));
        assertFalse(retry.claim().reviewing());
        assertEquals(2, claimService.auditEvents(id).size());
    }

    @Test
    void independentClaimsCanBeAcquiredTogether() {
        var first = TestData.labeledClaim("CLM-0001");
        var second = TestData.labeledClaim("CLM-0006");
        claimService.submit(first, "first-review");
        claimService.submit(second, "second-review");
        var a = claimService.acquireReview(first.claimId());
        var b = claimService.acquireReview(second.claimId());
        claimService.releaseReview(a);
        assertTrue(claimService.getClaim(second.claimId()).reviewing());
        claimService.releaseReview(b);
    }

    @Test
    void routeIsPersistedWithAuditChain() {
        Claim claim = TestData.labeledClaim("CLM-0001");
        claimService.submit(claim, "idem-route");
        RuleEvaluation evaluation = ruleEngine.evaluate(claim, TestData.historyClaims());
        RouteDecision decision = guardrails.decide(evaluation);
        assertEquals(Action.AUTO_APPROVE, decision.action());

        ClaimRecord routed = claimService.recordRoute(claimService.acquireReview(claim.claimId()), decision);
        assertEquals(ClaimStatus.AUTO_APPROVED, routed.status());
        assertEquals(1, routed.version());

        List<AuditEvent> events = claimService.auditEvents(claim.claimId());
        assertEquals(List.of("claim_submitted", "route_decided"),
                events.stream().map(AuditEvent::eventType).toList());
        AuditVerificationResult verification = claimService.verifyAudit(claim.claimId());
        assertTrue(verification.ok());
        assertEquals(2, verification.checkedEvents());
    }

    @Test
    void humanReviewPausesAndCanBeApproved() {
        Claim claim = TestData.labeledClaim("CLM-0006");
        claimService.submit(claim, "idem-human");
        RuleEvaluation evaluation = ruleEngine.evaluate(claim, TestData.historyClaims());
        RouteDecision decision = guardrails.decide(evaluation);
        assertEquals(Action.HUMAN_REVIEW, decision.action());

        ClaimRecord pending = claimService.recordRoute(claimService.acquireReview(claim.claimId()), decision);
        assertEquals(ClaimStatus.PENDING_HUMAN_REVIEW, pending.status());
        ReviewTaskEntity task = reviewTaskMapper.selectOne(
                new LambdaQueryWrapper<ReviewTaskEntity>().eq(ReviewTaskEntity::getClaimId, claim.claimId())
        );
        assertTrue(task != null && "pending".equals(task.getStatus()));

        assertThrows(IllegalArgumentException.class, () -> claimService.applyHumanDecision(
                claim.claimId(),
                pending.version(),
                "reviewer-1",
                ReviewerDecision.REJECT,
                " "
        ));

        ClaimRecord approved = claimService.applyHumanDecision(
                claim.claimId(),
                pending.version(),
                "reviewer-1",
                ReviewerDecision.APPROVE,
                "receipt verified"
        );
        assertEquals(ClaimStatus.APPROVED, approved.status());
        assertEquals(2, approved.version());
        assertTrue(claimService.verifyAudit(claim.claimId()).ok());
        assertEquals(3, claimService.auditEvents(claim.claimId()).size());
    }

    @Test
    void tamperingWithStoredPayloadBreaksAuditVerification() {
        Claim claim = TestData.labeledClaim("CLM-0001");
        claimService.submit(claim, "idem-tamper");
        AuditEventEntity event = auditEventMapper.selectByClaimOrderBySeq(claim.claimId()).get(0);
        event.setPayload("{\"tampered\":true}");
        auditEventMapper.updateById(event);
        assertFalse(claimService.verifyAudit(claim.claimId()).ok());
    }

    @Test
    void concurrentDuplicateSubmissionsCreateOnlyOneClaim() throws Exception {
        Claim claim = TestData.labeledClaim("CLM-0002");
        int taskCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(taskCount);
        CountDownLatch ready = new CountDownLatch(taskCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<SubmissionResult>> futures = new ArrayList<>();
        try {
            for (int index = 0; index < taskCount; index++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    return claimService.submit(claim, "same-key");
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            int created = 0;
            for (Future<SubmissionResult> future : futures) {
                if (future.get(20, TimeUnit.SECONDS).created()) {
                    created++;
                }
            }
            assertEquals(1, created);
        } finally {
            executor.shutdownNow();
        }
        assertEquals(1, claimMapper.selectCount(new LambdaQueryWrapper<>()));
        assertEquals(1, claimService.auditEvents(claim.claimId()).size());
    }

    @Test
    void concurrentWithdrawalAndApprovalCannotBothWin() throws Exception {
        var claim = TestData.labeledClaim("CLM-0006");
        String id = claim.claimId();
        claimService.submit(claim, "withdraw-race");
        var pending = claimService.recordRoute(claimService.acquireReview(id),
                guardrails.decide(ruleEngine.evaluate(claim, TestData.historyClaims())));
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var withdraw = pool.submit(() -> {
                start.await();
                try {
                    claimService.withdraw(id, pending.version(), claim.employeeId());
                    return true;
                } catch (com.claimguard.service.exception.InvalidStateTransitionException expected) {
                    return false;
                }
            });
            var approve = pool.submit(() -> {
                start.await();
                try {
                    claimService.applyHumanDecision(id, pending.version(), "finance", ReviewerDecision.APPROVE, "ok");
                    return true;
                } catch (ConcurrencyConflictException expected) {
                    return false;
                }
            });
            start.countDown();
            assertTrue(withdraw.get(10,TimeUnit.SECONDS) ^ approve.get(10,TimeUnit.SECONDS));
            assertEquals(2, claimService.getClaim(id).version());
            assertEquals(3, claimService.auditEvents(id).size());
            assertTrue(claimService.verifyAudit(id).ok());
            assertTrue(claimService.pendingHumanReviews().isEmpty());
            assertFalse("pending".equals(reviewTaskMapper.selectOne(null).getStatus()));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentHumanApprovalsOnlyOneWins() throws Exception {
        Claim claim = TestData.labeledClaim("CLM-0006");
        claimService.submit(claim, "idem-race");
        RuleEvaluation evaluation = ruleEngine.evaluate(claim, TestData.historyClaims());
        RouteDecision decision = guardrails.decide(evaluation);
        ClaimRecord pending = claimService.recordRoute(claimService.acquireReview(claim.claimId()), decision);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<String> one = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                try {
                    claimService.applyHumanDecision(
                            claim.claimId(), pending.version(), "reviewer-1",
                            ReviewerDecision.APPROVE, "ok"
                    );
                    return "ok";
                } catch (ConcurrencyConflictException exception) {
                    return "conflict";
                }
            });
            Future<String> two = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                try {
                    claimService.applyHumanDecision(
                            claim.claimId(), pending.version(), "reviewer-2",
                            ReviewerDecision.APPROVE, "ok"
                    );
                    return "ok";
                } catch (ConcurrencyConflictException exception) {
                    return "conflict";
                }
            });
            start.countDown();
            List<String> outcomes = List.of(one.get(20, TimeUnit.SECONDS), two.get(20, TimeUnit.SECONDS));
            assertEquals(1, outcomes.stream().filter("ok"::equals).count());
            assertEquals(1, outcomes.stream().filter("conflict"::equals).count());
        } finally {
            executor.shutdownNow();
        }
        com.claimguard.persistence.entity.ClaimEntity finalClaim = claimMapper.selectOne(
                new LambdaQueryWrapper<com.claimguard.persistence.entity.ClaimEntity>()
                        .eq(com.claimguard.persistence.entity.ClaimEntity::getClaimId, claim.claimId())
        );
        assertEquals(ClaimStatus.APPROVED.value(), finalClaim.getStatus());
    }
}
