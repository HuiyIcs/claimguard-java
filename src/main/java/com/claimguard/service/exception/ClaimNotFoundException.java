package com.claimguard.service.exception;

public class ClaimNotFoundException extends RuntimeException {
    public ClaimNotFoundException(String claimId) {
        super("claim not found: " + claimId);
    }
}
