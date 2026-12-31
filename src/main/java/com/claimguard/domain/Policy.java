package com.claimguard.domain;

public record Policy(
        String id,
        String title,
        String category,
        String text,
        PolicyRule rule
) {
    public Policy {
        if (id == null || id.isBlank() || title == null || title.isBlank()
                || category == null || category.isBlank() || text == null || text.isBlank()) {
            throw new IllegalArgumentException("policy fields must not be blank");
        }
    }
}
