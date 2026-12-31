package com.claimguard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum ReviewerDecision {
    APPROVE("approve"),
    REQUEST_INFO("request_info"),
    REJECT("reject");

    private final String value;

    ReviewerDecision(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    @JsonCreator
    public static ReviewerDecision fromValue(String value) {
        if (value == null) {
            throw new IllegalArgumentException("reviewer decision must not be null");
        }
        for (ReviewerDecision decision : values()) {
            if (decision.value.equalsIgnoreCase(value)) {
                return decision;
            }
        }
        throw new IllegalArgumentException("unknown reviewer decision: " + value);
    }
}
