package com.claimguard.agent;

public class AgentReviewException extends RuntimeException {
    public AgentReviewException(String message) {
        super(message);
    }

    public AgentReviewException(String message, Throwable cause) {
        super(message, cause);
    }
}
