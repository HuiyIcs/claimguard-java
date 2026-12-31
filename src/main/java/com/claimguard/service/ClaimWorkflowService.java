package com.claimguard.service;

import com.claimguard.agent.ClaimReviewOrchestrator;
import com.claimguard.domain.ClaimReviewResult;
import org.springframework.stereotype.Service;

@Service
public class ClaimWorkflowService {

    private final ClaimService claimService;
    private final ClaimReviewOrchestrator orchestrator;

    public ClaimWorkflowService(
            ClaimService claimService,
            ClaimReviewOrchestrator orchestrator
    ) {
        this.claimService = claimService;
        this.orchestrator = orchestrator;
    }

    public ClaimReviewResult reviewAndRecord(String claimId) {
        return execute(claimService.acquireReview(claimId));
    }

    public ClaimReviewResult retry(String id, int version, String actor) {
        return execute(claimService.retryFailedReview(id, version, actor));
    }

    private ClaimReviewResult execute(ClaimService.ReviewLease lease) {
        try {
            // The short acquisition transaction has already committed before any model I/O.
            var current = lease.record();
            var matches = claimService.matchingReceiptUses(current.claim());
            var decision = orchestrator.review(current.claim(), matches, current.threadId());
            return new ClaimReviewResult(claimService.recordRoute(lease, decision), decision);
        } catch (RuntimeException | Error failure) {
            try {
                claimService.releaseReview(lease);
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure); // DB expiry is the last resort.
            }
            throw failure;
        }
    }
}
