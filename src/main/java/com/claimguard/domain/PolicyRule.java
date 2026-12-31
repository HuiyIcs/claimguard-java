package com.claimguard.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public record PolicyRule(String type, Map<String, Object> params) {
    public PolicyRule {
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("policy rule type must not be blank");
        }
        params = params == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(params));
    }
}
