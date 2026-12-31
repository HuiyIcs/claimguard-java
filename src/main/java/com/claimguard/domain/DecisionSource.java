package com.claimguard.domain;

import com.fasterxml.jackson.annotation.JsonValue;

public enum DecisionSource {
    RULES_ONLY("rules_only"),
    MODEL_CONFIRMED("model_confirmed"),
    MODEL_ESCALATED("model_escalated"),
    FALLBACK_HUMAN("fallback_human");

    private final String value;

    DecisionSource(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }
}
