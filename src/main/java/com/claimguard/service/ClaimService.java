package com.claimguard.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.claimguard.domain.Action;
import com.claimguard.domain.AuditEvent;
import com.claimguard.domain.AuditVerificationResult;
import com.claimguard.domain.Category;
import com.claimguard.domain.Claim;
import com.claimguard.domain.ClaimItem;
import com.claimguard.domain.ClaimRecord;
import com.claimguard.domain.ClaimStatus;
import com.claimguard.domain.ReceiptUse;
import com.claimguard.domain.ReviewerDecision;
import com.claimguard.domain.RouteDecision;
import com.claimguard.domain.SubmissionResult;
import com.claimguard.persistence.entity.ClaimEntity;
import com.claimguard.persistence.entity.ClaimItemEntity;
import com.claimguard.persistence.entity.ReviewTaskEntity;
import com.claimguard.persistence.mapper.ClaimItemMapper;
import com.claimguard.persistence.mapper.ClaimMapper;
import com.claimguard.persistence.mapper.ReviewTaskMapper;
import com.claimguard.service.exception.ClaimConflictException;
import com.claimguard.service.exception.ReviewInProgressException;
import com.claimguard.service.exception.ClaimNotFoundException;
import com.claimguard.service.exception.ConcurrencyConflictException;
import com.claimguard.service.exception.IdempotencyConflictException;
import com.claimguard.service.exception.InvalidStateTransitionException;
import com.claimguard.support.JsonSupport;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ClaimService {

    private static final String TASK_STATUS_PENDING = "pending";
    private static final String TASK_STATUS_COMPLETED = "completed";

    private final int reviewLeaseSeconds;
    private final Map<String,Object> receiptPolicy;
    private final Receipts receipts;
    private final java.math.BigDecimal departmentLimit;
    private final java.math.BigDecimal directorLimit;
    private final ClaimMapper claimMapper;
    private final ClaimItemMapper claimItemMapper;
    private final ReviewTaskMapper reviewTaskMapper;
    private final AuditLedgerService auditLedgerService;
    private final TransactionTemplate transactionTemplate;

    public ClaimService(
            Receipts receipts, com.claimguard.policy.PolicyStore policies,
            ClaimMapper claimMapper,
            ClaimItemMapper claimItemMapper,
            ReviewTaskMapper reviewTaskMapper,
            AuditLedgerService auditLedgerService,
            PlatformTransactionManager transactionManager,
            @Value("${claimguard.review-lease-seconds:300}") int reviewLeaseSeconds
    ) {
        if (reviewLeaseSeconds < 1) throw new IllegalArgumentException("Review lease must be positive");
        this.reviewLeaseSeconds = reviewLeaseSeconds;
        this.receipts=receipts;
        this.receiptPolicy = policies.get("POL-RCPT-001").rule().params();
        var limits=policies.get("POL-APPROVAL-001").rule().params();
        departmentLimit=new java.math.BigDecimal(limits.get("auto_approve_max").toString());
        directorLimit=new java.math.BigDecimal(limits.get("department_max").toString());
        this.claimMapper = claimMapper;
        this.claimItemMapper = claimItemMapper;
        this.reviewTaskMapper = reviewTaskMapper;
        this.auditLedgerService = auditLedgerService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * Submit a claim with an idempotency key.
     *
     * <p>The fast path checks the key before opening a transaction. Concurrent
     * first requests are serialized by the database unique constraint; the loser
     * re-reads the winner's row and returns the same record.</p>
     */
    public SubmissionResult submit(Claim claim, String idempotencyKey) {
        return submit(claim,idempotencyKey,List.of());
    }

    public SubmissionResult submit(Claim claim, String idempotencyKey,List<Receipts.Upload> uploads) {
        var images=receipts.validate(claim,uploads);
        String key = idempotencyKey == null ? null : idempotencyKey.strip();
        if (key == null || key.isEmpty()) {
            throw new IllegalArgumentException("idempotency_key must not be empty");
        }
        String requestHash = images.isEmpty()? JsonSupport.claimRequestHash(claim)
                : JsonSupport.sha256(JsonSupport.canonicalJson(List.of(claim,receipts.hashes(images))));

        ClaimEntity existingByKey = findByIdempotencyKey(key);
        if (existingByKey != null) {
            ensureSameRequest(existingByKey, requestHash);
            return new SubmissionResult(false, toRecord(existingByKey));
        }

        try {
            ClaimRecord created = transactionTemplate.execute(status -> createNew(claim, key, requestHash, images));
            return new SubmissionResult(true, created);
        } catch (DataIntegrityViolationException exception) {
            ClaimEntity raced = findByIdempotencyKey(key);
            if (raced != null) {
                ensureSameRequest(raced, requestHash);
                return new SubmissionResult(false, toRecord(raced));
            }
            ClaimEntity duplicateClaimId = findByClaimId(claim.claimId());
            if (duplicateClaimId != null) {
                throw new ClaimConflictException("claim_id already exists: " + claim.claimId());
            }
            throw exception;
        }
    }

    private ClaimRecord createNew(Claim claim, String idempotencyKey, String requestHash,List<Receipts.Image> images) {
        if (findByClaimId(claim.claimId()) != null) {
            throw new ClaimConflictException("claim_id already exists: " + claim.claimId());
        }
        LocalDateTime now = JsonSupport.nowUtcMicros();
        ClaimEntity claimEntity = ClaimEntity.builder()
                .claimId(claim.claimId())
                .idempotencyKey(idempotencyKey)
                .requestHash(requestHash)
                .employeeId(claim.employeeId())
                .department(claim.department())
                .submittedDate(claim.submittedDate())
                .notes(claim.notes())
                .status(ClaimStatus.RECEIVED.value())
                .version(0)
                .threadId(claim.claimId())
                .createdAt(now)
                .updatedAt(now)
                .build();
        claimMapper.insert(claimEntity);
        for (ClaimItem item : claim.items()) {
            claimItemMapper.insert(toItemEntity(claim.claimId(), item));
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        receipts.save(claim.claimId(),0,images);
        payload.put("receipt_hashes",receipts.hashes(images));
        payload.put("employee_id", claim.employeeId());
        payload.put("item_count", claim.items().size());
        payload.put("total_amount", claim.totalAmount().toPlainString());
        auditLedgerService.append(claim.claimId(), "claim_submitted", "employee", payload, now);
        return toRecord(claimEntity, claim);
    }

    @Transactional(readOnly = true)
    public ClaimRecord getClaim(String claimId) {
        ClaimEntity entity = findByClaimId(claimId);
        if (entity == null) {
            throw new ClaimNotFoundException(claimId);
        }
        return toRecord(entity);
    }

    @Transactional(readOnly = true)
    public List<ReceiptUse> matchingReceiptUses(Claim claim) {
        List<String> receiptIds = claim.receiptIds().stream().distinct().toList();
        if (receiptIds.isEmpty()) return List.of();
        // Some MySQL collations match different spellings. Preserve the rule's exact ID comparison.
        var requested = java.util.Set.copyOf(receiptIds);
        return claimItemMapper.findReceiptUses(receiptIds, claim.claimId()).stream()
                .filter(use -> requested.contains(use.receiptId()))
                .distinct()
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ClaimRecord> pendingHumanReviews() {
        return claimsByStatus(ClaimStatus.PENDING_HUMAN_REVIEW);
    }

    @Transactional(readOnly = true)
    public List<ClaimRecord> receivedClaims() {
        return claimsByStatus(ClaimStatus.RECEIVED);
    }

    @Transactional(readOnly = true)
    public List<ClaimRecord> visibleClaims(String employee, String department) {
        var rows = claimMapper.selectList(new LambdaQueryWrapper<ClaimEntity>()
                .eq(department!=null,ClaimEntity::getDepartment,department)
                .eq(employee != null, ClaimEntity::getEmployeeId, employee)
                .orderByDesc(ClaimEntity::getCreatedAt));
        if (rows.isEmpty()) return List.of();
        var items = claimItemMapper.selectList(new LambdaQueryWrapper<ClaimItemEntity>()
                .in(ClaimItemEntity::getClaimId, rows.stream().map(ClaimEntity::getClaimId).toList())
                .orderByAsc(ClaimItemEntity::getItemId))
                .stream().collect(java.util.stream.Collectors.groupingBy(ClaimItemEntity::getClaimId));
        return rows.stream().map(row -> toRecord(row, toClaim(row, items.get(row.getClaimId())))).toList();
    }

    private List<ClaimRecord> claimsByStatus(ClaimStatus status) {
        return claimMapper.selectList(
                        new LambdaQueryWrapper<ClaimEntity>()
                                .eq(ClaimEntity::getStatus, status.value())
                                .orderByAsc(ClaimEntity::getUpdatedAt)
                ).stream()
                .map(this::toRecord)
                .toList();
    }

    @Transactional(readOnly = true)
    public AuditVerificationResult verifyAudit(String claimId) {
        return auditLedgerService.verify(claimId);
    }

    @Transactional(readOnly = true)
    public List<AuditEvent> auditEvents(String claimId) {
        return auditLedgerService.events(claimId);
    }

    record ReviewLease(ClaimRecord record, String token) {}

    @Transactional
    ReviewLease acquireReview(String claimId) {
        String token = UUID.randomUUID().toString();
        int acquired = claimMapper.acquireReview(claimId, token, reviewLeaseSeconds, UUID.randomUUID().toString());
        ClaimRecord current = getClaim(claimId);
        if (acquired != 1) {
            if (current.status() == ClaimStatus.RECEIVED) throw new ReviewInProgressException();
            throw new InvalidStateTransitionException("单据已经处理，请刷新查看审核结果。");
        }
        return new ReviewLease(current, token);
    }

    @Transactional
    void releaseReview(ReviewLease lease) {
        claimMapper.releaseReview(lease.record().claim().claimId(), lease.token());
    }

    @Transactional
    ClaimRecord recordRoute(ReviewLease lease, RouteDecision routeDecision) {
        String claimId = lease.record().claim().claimId();
        int expectedVersion = lease.record().version();
        if (!claimId.equals(routeDecision.claimId())) {
            throw new IllegalArgumentException("route decision claim id does not match");
        }
        ClaimEntity existing = claimMapper.selectForUpdate(claimId);
        if (existing == null) {
            throw new ClaimNotFoundException(claimId);
        }
        if (existing.getVersion() != expectedVersion) {
            throw new ConcurrencyConflictException(
                    "expected version " + expectedVersion + ", got " + existing.getVersion()
            );
        }
        if (!ClaimStatus.RECEIVED.value().equals(existing.getStatus())) {
            throw new InvalidStateTransitionException(
                    "claim " + claimId + " is already " + existing.getStatus()
            );
        }
        ClaimStatus targetStatus = routeDecision.status();
        String nextRole=targetStatus==ClaimStatus.PENDING_HUMAN_REVIEW?
                (toRecord(existing).claim().totalAmount().compareTo(departmentLimit)>0?"MANAGER":"FINANCE"):null;
        LocalDateTime now = JsonSupport.nowUtcMicros();
        boolean retryable = !existing.isRetryUsed() && routeDecision.modelAction() == null
                && routeDecision.decisionSource() == com.claimguard.domain.DecisionSource.FALLBACK_HUMAN
                && targetStatus == ClaimStatus.PENDING_HUMAN_REVIEW;
        int updated = claimMapper.finishReview(claimId, expectedVersion, lease.token(),
                targetStatus.value(), nextRole, now, retryable);
        if (updated != 1) {
            throw new ConcurrencyConflictException("本次审核已超时或已由其他请求接管，请刷新单据后再试。");
        }
        existing.setReviewUntil(null);
        existing.setRetryable(retryable);
        existing.setApprovalRole(nextRole);
        existing.setStatus(targetStatus.value());
        existing.setVersion(existing.getVersion() + 1);
        existing.setUpdatedAt(now);

        if (routeDecision.action() == Action.HUMAN_REVIEW) {
            reviewTaskMapper.insert(ReviewTaskEntity.builder()
                    .taskId(UUID.randomUUID().toString())
                    .claimId(claimId)
                    .reason(routeDecision.reason())
                    .status(TASK_STATUS_PENDING)
                    .version(0)
                    .createdAt(now)
                    .updatedAt(now)
                    .build());
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("action", routeDecision.action().value());
        payload.put("from_status", ClaimStatus.RECEIVED.value());
        payload.put("next_role",nextRole);
        payload.put("to_status", targetStatus.value());
        payload.put("reason", routeDecision.reason());
        payload.put("version", existing.getVersion());
        payload.put("retryable", retryable);
        payload.put("decision_source", routeDecision.decisionSource().value());
        payload.put("model_action", routeDecision.modelAction() == null ? null : routeDecision.modelAction().value());
        payload.put("confidence", routeDecision.confidence());
        payload.put("total_amount", routeDecision.totalAmount() == null
                ? null
                : routeDecision.totalAmount().toPlainString());
        payload.put("finding_codes", routeDecision.findings().stream()
                .map(finding -> finding.code()).distinct().sorted().toList());
        payload.put("policy_ids", routeDecision.policyIds());
        payload.put("materials", routeDecision.materials());
        payload.put("receipt_checks", lease.record().claim().items().stream()
                .map(item -> com.claimguard.rules.RuleEngine.checkReceipt(item, receiptPolicy)).toList());
        payload.put("findings", routeDecision.findings().stream()
                .map(f -> Map.of("code", f.code(), "message", f.message(), "action", f.action().value(),
                        "source", "model".equals(f.details().get("source")) ? "model" : "rule"))
                .toList());
        auditLedgerService.append(claimId, "route_decided", "system", payload, now);
        return toRecord(existing);
    }

    @Transactional
    public ClaimRecord applyHumanDecision(
            String claimId,
            int expectedVersion,
            String reviewer,
            ReviewerDecision decision,
            String comment
    ) {
        return decide(claimId,expectedVersion,reviewer,"FINANCE",null,decision,comment);
    }

    @Transactional
    public ClaimRecord decide(String claimId,int expectedVersion,String reviewer,String role,String department,
                              ReviewerDecision decision,String comment) {
        if (reviewer == null || reviewer.isBlank()) {
            throw new IllegalArgumentException("reviewer must not be empty");
        }
        if (decision == null) {
            throw new IllegalArgumentException("decision must not be null");
        }
        if (decision != ReviewerDecision.APPROVE && (comment == null || comment.isBlank())) {
            throw new IllegalArgumentException("a rejection requires a comment");
        }
        ClaimEntity existing = claimMapper.selectForUpdate(claimId);
        if (existing == null) {
            throw new ClaimNotFoundException(claimId);
        }
        if (existing.getVersion() != expectedVersion) {
            throw new ConcurrencyConflictException(
                    "expected version " + expectedVersion + ", got " + existing.getVersion()
            );
        }
        if (!ClaimStatus.PENDING_HUMAN_REVIEW.value().equals(existing.getStatus())) {
            throw new InvalidStateTransitionException(
                    "claim " + claimId + " is " + existing.getStatus() + ", not pending_human_review"
            );
        }
        if (!role.equals(existing.getApprovalRole()) || existing.getEmployeeId().equalsIgnoreCase(reviewer)
                || ("MANAGER".equals(role) && !existing.getDepartment().equals(department))) {
            throw new org.springframework.security.access.AccessDeniedException("not assigned to this stage");
        }
        ReviewTaskEntity task = reviewTaskMapper.selectOne(new LambdaQueryWrapper<ReviewTaskEntity>()
                .eq(ReviewTaskEntity::getClaimId, claimId)
                .eq(ReviewTaskEntity::getStatus, TASK_STATUS_PENDING));
        if (task == null) {
            throw new InvalidStateTransitionException("no pending review task for claim " + claimId);
        }

        String nextRole=null;
        if(decision==ReviewerDecision.APPROVE && "MANAGER".equals(role)) {
            nextRole=toRecord(existing).claim().totalAmount().compareTo(directorLimit)>0?"DIRECTOR":"FINANCE";
        }
        ClaimStatus targetStatus = switch(decision) {
            case REQUEST_INFO -> ClaimStatus.NEEDS_INFO;
            case APPROVE -> nextRole==null?ClaimStatus.APPROVED:ClaimStatus.PENDING_HUMAN_REVIEW;
            case REJECT -> ClaimStatus.REJECTED;
        };
        LocalDateTime now = JsonSupport.nowUtcMicros();
        int updated = claimMapper.updateStatusIfVersion(
                claimId,
                expectedVersion,
                ClaimStatus.PENDING_HUMAN_REVIEW.value(),
                targetStatus.value(),
                nextRole,
                now
        );
        if (updated != 1) {
            throw new ConcurrencyConflictException("claim state changed concurrently");
        }
        existing.setApprovalRole(nextRole);
        existing.setStatus(targetStatus.value());
        existing.setVersion(existing.getVersion() + 1);
        existing.setUpdatedAt(now);

        existing.setRetryable(false);
        task.setStatus(TASK_STATUS_COMPLETED);
        task.setAssignedTo(reviewer.strip());
        task.setDecision(decision.value());
        task.setComment(comment == null ? "" : comment.strip());
        task.setVersion(task.getVersion() + 1);
        task.setUpdatedAt(now);
        reviewTaskMapper.updateById(task);

        Map<String, Object> payload = new LinkedHashMap<>();
        if(nextRole!=null) {
            reviewTaskMapper.insert(ReviewTaskEntity.builder().taskId(UUID.randomUUID().toString())
                .claimId(claimId).status(TASK_STATUS_PENDING).reason("部门已通过，等待终审")
                .version(0).createdAt(now).updatedAt(now).build());
        }
        payload.put("reviewer_role",role);
        payload.put("decision", decision.value());
        payload.put("from_status", ClaimStatus.PENDING_HUMAN_REVIEW.value());
        payload.put("next_role",nextRole);
        payload.put("to_status", targetStatus.value());
        payload.put("comment", comment == null ? "" : comment);
        payload.put("version", existing.getVersion());
        auditLedgerService.append(claimId, "human_decision", reviewer.strip(), payload, now);
        return toRecord(existing);
    }

    private void closePendingTask(String id, String status, LocalDateTime now) {
        int changed = reviewTaskMapper.update(null,
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<ReviewTaskEntity>()
                        .eq(ReviewTaskEntity::getClaimId, id)
                        .eq(ReviewTaskEntity::getStatus, TASK_STATUS_PENDING)
                        .set(ReviewTaskEntity::getStatus, status)
                        .set(ReviewTaskEntity::getUpdatedAt, now)
                        .setSql("version = version + 1"));
        if (changed != 1) throw new InvalidStateTransitionException("审批任务已变更，请刷新单据");
    }

    @Transactional
    public ClaimRecord withdraw(String id, int version, String employee) {
        var row = claimMapper.selectForUpdate(id);
        if (row == null || !row.getEmployeeId().equals(employee)) throw new ClaimNotFoundException(id);
        var now = JsonSupport.nowUtcMicros();
        if (claimMapper.withdraw(id, employee, version, now) != 1)
            throw new InvalidStateTransitionException("单据已变更、审核正在执行或已结束，无法撤回。请刷新后核对。");
        if (ClaimStatus.PENDING_HUMAN_REVIEW.value().equals(row.getStatus())) {
            closePendingTask(id, "withdrawn", now);
        }
        auditLedgerService.append(id, "claim_withdrawn", employee, Map.of(
                "from_status", row.getStatus(), "to_status", "withdrawn", "version", version + 1), now);
        return getClaim(id);
    }

    // Close the old task and reserve the new attempt in one transaction.
    @Transactional
    ReviewLease retryFailedReview(String id, int version, String actor) {
        var row = claimMapper.selectForUpdate(id);
        if (row == null) throw new ClaimNotFoundException(id);
        if (row.getEmployeeId().equalsIgnoreCase(actor))
            throw new org.springframework.security.access.AccessDeniedException("cannot retry own claim");
        var now = JsonSupport.nowUtcMicros();
        if (claimMapper.reopenFailedReview(id, version, id + ":v" + (version + 1), now) != 1)
            throw new InvalidStateTransitionException("仅可对尚未人工处理的模型故障重试一次，请刷新核对。");
        closePendingTask(id, "superseded", now);
        auditLedgerService.append(id, "review_retried", actor, Map.of(
                "from_status", row.getStatus(), "to_status", "received", "version", version + 1), now);
        return acquireReview(id);
    }

    @Transactional
    public ClaimRecord resubmit(Claim claim,int version,List<Receipts.Upload> uploads) {
        var images=receipts.validate(claim,uploads);
        String id=claim.claimId();
        ClaimEntity row=claimMapper.selectForUpdate(id);
        if(row==null || !row.getEmployeeId().equals(claim.employeeId()))throw new ClaimNotFoundException(id);
        if(row.getVersion()!=version || !List.of("needs_info", "withdrawn").contains(row.getStatus()))
            throw new InvalidStateTransitionException("单据已变更，只有待补件或已撤回的申请可以重新提交");
        Claim before=toRecord(row).claim();
        if(!before.department().equals(claim.department()) || !before.submittedDate().equals(claim.submittedDate())
                || !before.items().stream().map(ClaimItem::itemId).toList().equals(claim.items().stream().map(ClaimItem::itemId).toList()))
            throw new IllegalArgumentException("补件须保留原部门、日期和明细编号");
        LocalDateTime now=JsonSupport.nowUtcMicros();
        if(claimMapper.updateStatusIfVersion(id,version,row.getStatus(),"received",null,now)!=1)
            throw new ConcurrencyConflictException("单据状态已变更");
        boolean withdrawn = row.getStatus().equals("withdrawn");
        row.setRetryable(false);
        row.setRetryUsed(false);
        row.setStatus("received");
        row.setVersion(version+1);
        row.setThreadId(id+":v"+(version+1));
        row.setUpdatedAt(now);
        row.setNotes(claim.notes());
        claimMapper.updateById(row);
        claimItemMapper.delete(new LambdaQueryWrapper<ClaimItemEntity>().eq(ClaimItemEntity::getClaimId,id));
        for(var item:claim.items())claimItemMapper.insert(toItemEntity(id,item));
        receipts.save(id,version+1,images);
        auditLedgerService.append(id,"claim_resubmitted",row.getEmployeeId(),Map.of(
            "from_status",withdrawn ? "withdrawn" : "needs_info","to_status","received","version",version+1,
            "old_request_hash",JsonSupport.claimRequestHash(before),"new_request_hash",JsonSupport.claimRequestHash(claim),
            "receipt_hashes",receipts.hashes(images)),now);
        return toRecord(row,claim);
    }

    private ClaimEntity findByIdempotencyKey(String idempotencyKey) {
        return claimMapper.selectOne(new LambdaQueryWrapper<ClaimEntity>()
                .eq(ClaimEntity::getIdempotencyKey, idempotencyKey));
    }

    private ClaimEntity findByClaimId(String claimId) {
        return claimMapper.selectOne(new LambdaQueryWrapper<ClaimEntity>()
                .eq(ClaimEntity::getClaimId, claimId));
    }

    private static void ensureSameRequest(ClaimEntity existing, String requestHash) {
        if (!existing.getRequestHash().equals(requestHash)) {
            throw new IdempotencyConflictException(
                    "idempotency key already used with a different claim payload"
            );
        }
    }

    // Display hint only. The database clock and token decide who can commit.
    private static boolean isReviewing(ClaimEntity entity) {
        return entity.getReviewUntil() != null && entity.getReviewUntil().isAfter(java.time.Instant.now());
    }

    private ClaimRecord toRecord(ClaimEntity entity) {
        List<ClaimItemEntity> itemEntities = claimItemMapper.selectList(
                new LambdaQueryWrapper<ClaimItemEntity>()
                        .eq(ClaimItemEntity::getClaimId, entity.getClaimId())
                        .orderByAsc(ClaimItemEntity::getItemId)
        );
        Claim claim = toClaim(entity, itemEntities);
        return new ClaimRecord(
                claim,
                entity.getIdempotencyKey(),
                entity.getRequestHash(),
                ClaimStatus.fromValue(entity.getStatus()),
                entity.getVersion(),
                entity.getThreadId(),
                entity.getApprovalRole(),
                isReviewing(entity),
                entity.isRetryable(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private static ClaimRecord toRecord(ClaimEntity entity, Claim claim) {
        return new ClaimRecord(
                claim,
                entity.getIdempotencyKey(),
                entity.getRequestHash(),
                ClaimStatus.fromValue(entity.getStatus()),
                entity.getVersion(),
                entity.getThreadId(),
                entity.getApprovalRole(),
                isReviewing(entity),
                entity.isRetryable(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private static Claim toClaim(ClaimEntity entity, List<ClaimItemEntity> itemEntities) {
        List<ClaimItem> items = new ArrayList<>(itemEntities.size());
        for (ClaimItemEntity item : itemEntities) {
            items.add(new ClaimItem(
                    item.getItemId(),
                    Category.fromValue(item.getCategory()),
                    item.getAmount(),
                    item.getCurrency(),
                    item.getExpenseDate(),
                    item.getVendor(),
                    item.getDescription(),
                    item.getReceiptId(),
                    item.getAttendees(),
                    item.getNights(),
                    item.getBusinessPurpose(),
                    item.getClientName(),
                    item.getTravelClass()
            ));
        }
        return new Claim(
                entity.getClaimId(),
                entity.getEmployeeId(),
                entity.getDepartment(),
                entity.getSubmittedDate(),
                items,
                entity.getNotes()
        );
    }

    private static ClaimItemEntity toItemEntity(String claimId, ClaimItem item) {
        return ClaimItemEntity.builder()
                .claimId(claimId)
                .itemId(item.itemId())
                .category(item.category().value())
                .amount(item.amount())
                .currency(item.currency())
                .expenseDate(item.expenseDate())
                .vendor(item.vendor())
                .description(item.description())
                .receiptId(item.receiptId())
                .attendees(item.attendees())
                .nights(item.nights())
                .businessPurpose(item.businessPurpose())
                .clientName(item.clientName())
                .travelClass(item.travelClass())
                .build();
    }
}
