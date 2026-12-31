package com.claimguard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum ClaimStatus {
    RECEIVED("received"),
    NEEDS_INFO("needs_info"),
    PENDING_HUMAN_REVIEW("pending_human_review"),
    AUTO_APPROVED("auto_approved"),
    APPROVED("approved"),
    REJECTED("rejected"),
    WITHDRAWN("withdrawn");

    private final String value;

    ClaimStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    public static ClaimStatus statusFor(Action action) {
        return switch (action) {
            case AUTO_APPROVE -> AUTO_APPROVED;
            case NEEDS_INFO -> NEEDS_INFO;
            case HUMAN_REVIEW -> PENDING_HUMAN_REVIEW;
            case REJECT -> REJECTED;
        };
    }

    @JsonCreator
    public static ClaimStatus fromValue(String value) {
        if (value == null) {
            throw new IllegalArgumentException("claim status must not be null");
        }
        for (ClaimStatus status : values()) {
            if (status.value.equalsIgnoreCase(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("unknown claim status: " + value);
    }
}
