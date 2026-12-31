package com.claimguard.web;

import com.claimguard.domain.AuditEvent;
import com.claimguard.domain.AuditVerificationResult;
import com.claimguard.domain.Claim;
import com.claimguard.domain.ClaimRecord;
import com.claimguard.domain.ClaimFeedback;
import com.claimguard.domain.ClaimReviewResult;
import com.claimguard.domain.ReceiptUse;
import com.claimguard.domain.ReviewerDecision;
import com.claimguard.domain.SubmissionResult;
import com.claimguard.service.ClaimService;
import com.claimguard.service.ClaimWorkflowService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import com.claimguard.service.Receipts;
import com.claimguard.security.Directory;
import com.claimguard.service.exception.ClaimNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.AccessDeniedException;

@RestController
@RequestMapping("/api")
public class ClaimController {

    private final ClaimService claimService;
    private final Directory directory;
    private final Receipts receipts;
    private final com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver checkpoints;
    private final ClaimWorkflowService workflowService;

    public ClaimController(ClaimService claimService, ClaimWorkflowService workflowService, Directory directory,Receipts receipts,
            com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver checkpoints) {
        this.checkpoints=checkpoints;
        this.directory=directory;
        this.receipts=receipts;
        this.claimService = claimService;
        this.workflowService = workflowService;
    }

    @PostMapping("/claims")
    public ResponseEntity<SubmissionResult> submit(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody Claim claim, Authentication user
    ) {
        return create(new Application(claim,List.of(),null),idempotencyKey,user);
    }

    public record Application(Claim claim,List<Receipts.Upload> files,Integer expectedVersion) {}

    @PostMapping("/applications")
    public ResponseEntity<SubmissionResult> create(@RequestBody Application body,
            @RequestHeader("Idempotency-Key") String idempotencyKey, Authentication user) {
        Claim claim=body.claim();
        validate(claim,idempotencyKey,user);
        var account=directory.find(user.getName());
        if(account==null || !claim.department().equals(account.department()))throw new AccessDeniedException("department mismatch");
        SubmissionResult result=claimService.submit(claim,idempotencyKey,body.files());
        return ResponseEntity.status(result.created()?HttpStatus.CREATED:HttpStatus.OK).body(result);
    }

    @PostMapping("/claims/{id}/resubmit")
    public ClaimRecord resubmit(@PathVariable String id,@RequestBody Application body,Authentication user) {
        validate(body.claim(),"resubmit",user);
        if(body.expectedVersion()==null || !id.equals(body.claim().claimId()))
            throw new IllegalArgumentException("缺少原单号或版本");
        return claimService.resubmit(body.claim(),body.expectedVersion(),body.files());
    }

    private void validate(Claim claim,String idempotencyKey, Authentication user) {
        if(claim==null) throw new IllegalArgumentException("缺少单据");
        if (!user.getName().equals(claim.employeeId())) {
            throw new AccessDeniedException("employee identity mismatch");
        }
        if (!claim.claimId().matches("[A-Za-z0-9_-]{1,64}") || idempotencyKey.length() > 128
                || claim.department().length() > 128 || claim.items().size() > 50) {
            throw new IllegalArgumentException("请检查单号、部门和费用条数");
        }
        for (var item : claim.items()) {
            if (item.description().isBlank() || item.description().length() > 300) {
                throw new IllegalArgumentException("明细 " + item.itemId() + " 的消费描述不能为空且不能超过 300 个字符");
            }
            if (item.amount().scale() > 2 || item.amount().compareTo(java.math.BigDecimal.TEN.pow(10)) >= 0
                    || item.itemId().length() > 64 || item.vendor().length() > 255
                    || item.receiptId() != null && item.receiptId().length() > 128
                    || item.clientName() != null && item.clientName().length() > 255
                    || item.travelClass() != null && item.travelClass().length() > 64) {
                throw new IllegalArgumentException("请检查金额精度或费用字段长度");
            }
        }
    }

    private String role(Authentication user){
        return user.getAuthorities().iterator().next().getAuthority().substring(5);
    }

    private String department(Authentication user){
        var profile=directory.find(user.getName());
        if(profile==null) throw new AccessDeniedException("unknown employee");
        return profile.department();
    }

    // Only roles with global claim visibility may see cross-department matches.
    @GetMapping("/claims/{id}/receipt-matches")
    public List<ReceiptUse> receiptMatches(@PathVariable String id, Authentication user) {
        return claimService.matchingReceiptUses(getClaim(id, user).claim()).stream()
                .sorted(java.util.Comparator.comparing(ReceiptUse::receiptId).thenComparing(ReceiptUse::claimId))
                .toList();
    }

    @GetMapping("/claims/{id}/receipts")
    public List<Receipts.Info> receipts(@PathVariable String id, Authentication user) {
        getClaim(id,user);
        return receipts.list(id);
    }

    @GetMapping("/claims/{id}/receipts/{receipt}")
    public ResponseEntity<byte[]> receipt(@PathVariable String id,@PathVariable String receipt, Authentication user) {
        getClaim(id,user);
        return receipts.load(id,receipt).map(image->ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType(image.type()))
                .header("Cache-Control","private, no-store").body(image.bytes())).orElseGet(()->ResponseEntity.notFound().build());
    }

    @GetMapping("/claims")
    public List<ClaimRecord> list(Authentication user) {
        return claimService.visibleClaims("EMPLOYEE".equals(role(user))?user.getName():null,
                "MANAGER".equals(role(user))?department(user):null);
    }

    @GetMapping("/claims/{claimId}")
    public ClaimRecord getClaim(@PathVariable String claimId, Authentication user) {
        ClaimRecord record = claimService.getClaim(claimId);
        if (("EMPLOYEE".equals(role(user)) && !record.claim().employeeId().equals(user.getName()))
                || ("MANAGER".equals(role(user)) && !record.claim().department().equals(department(user)))) {
            throw new ClaimNotFoundException(claimId);
        }
        return record;
    }

    @GetMapping("/claims/{claimId}/feedback")
    public ClaimFeedback feedback(@PathVariable String claimId, Authentication user) {
        var record = getClaim(claimId, user);
        return ClaimFeedback.from(record.status(), claimService.auditEvents(claimId));
    }

    @PostMapping("/claims/{claimId}/review")
    public ClaimReviewResult review(@PathVariable String claimId) {
        return workflowService.reviewAndRecord(claimId);
    }

    public record VersionRequest(Integer expectedVersion) {
        int version() {
            if (expectedVersion == null || expectedVersion < 0) throw new IllegalArgumentException("缺少有效的单据版本");
            return expectedVersion;
        }
    }

    @PostMapping("/claims/{claimId}/withdraw")
    public ClaimRecord withdraw(@PathVariable String claimId, @RequestBody VersionRequest request, Authentication user) {
        return claimService.withdraw(claimId, request.version(), user.getName());
    }

    @PostMapping("/claims/{claimId}/retry")
    public ClaimReviewResult retry(@PathVariable String claimId, @RequestBody VersionRequest request, Authentication user) {
        return workflowService.retry(claimId, request.version(), user.getName());
    }

    @PostMapping("/claims/{claimId}/decision")
    public ClaimRecord decide(
            @PathVariable String claimId,
            @RequestBody HumanDecisionRequest request, Authentication user
    ) {
        if (request.expectedVersion() == null) {
            throw new IllegalArgumentException("expected_version is required");
        }
        ReviewerDecision decision = request.decision();
        return claimService.decide(
                claimId,
                request.expectedVersion(),
                user.getName(),role(user),"MANAGER".equals(role(user))?department(user):null,
                decision,
                request.comment()
        );
    }

    @GetMapping("/claims/{claimId}/audit")
    public List<AuditEvent> audit(@PathVariable String claimId, Authentication user) {
        getClaim(claimId,user);
        return claimService.auditEvents(claimId);
    }

    @GetMapping("/claims/{claimId}/audit/verify")
    public AuditVerificationResult verifyAudit(@PathVariable String claimId, Authentication user) {
        getClaim(claimId,user);
        return claimService.verifyAudit(claimId);
    }

    @GetMapping("/claims/{claimId}/checkpoints")
    public java.util.Map<String,Object> checkpoints(@PathVariable String claimId, Authentication user) {
        var record=getClaim(claimId,user);
        var config=com.alibaba.cloud.ai.graph.RunnableConfig.builder().threadId(record.threadId()).build();
        return java.util.Map.of("count",checkpoints.list(config).size(),"thread",record.threadId(),
                "storage",checkpoints instanceof com.claimguard.agent.RedisCheckpoints?"Redis":"Memory");
    }

    @GetMapping("/reviews/received")
    public List<ClaimRecord> receivedReviews() {
        return claimService.receivedClaims();
    }

    @GetMapping("/reviews/pending")
    public List<ClaimRecord> pendingReviews() {
        return claimService.pendingHumanReviews();
    }
}
