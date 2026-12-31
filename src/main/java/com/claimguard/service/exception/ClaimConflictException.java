package com.claimguard.service.exception;

public class ClaimConflictException extends RuntimeException {
    public ClaimConflictException(String message) {
        super(message);
    }
}
