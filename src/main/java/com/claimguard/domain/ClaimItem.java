package com.claimguard.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ClaimItem(
        String itemId,
        Category category,
        BigDecimal amount,
        String currency,
        LocalDate expenseDate,
        String vendor,
        String description,
        String receiptId,
        Integer attendees,
        Integer nights,
        String businessPurpose,
        String clientName,
        String travelClass
) {
    public ClaimItem {
        itemId = requireText(itemId, "itemId");
        if (category == null) {
            throw new IllegalArgumentException("category must not be null");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be greater than zero");
        }
        if (expenseDate == null) {
            throw new IllegalArgumentException("expenseDate must not be null");
        }
        vendor = requireText(vendor, "vendor");

        currency = normalizeBlankToNull(currency);
        if (currency == null) {
            currency = "CNY";
        }
        currency = currency.toUpperCase(java.util.Locale.ROOT);
        if (currency.length() != 3 || !currency.chars().allMatch(Character::isLetter)) {
            throw new IllegalArgumentException("currency must be a 3-letter code");
        }

        description = description == null ? "" : description.strip();
        receiptId = normalizeBlankToNull(receiptId);
        businessPurpose = normalizeBlankToNull(businessPurpose);
        clientName = normalizeBlankToNull(clientName);
        travelClass = normalizeBlankToNull(travelClass);
        if (travelClass != null) {
            travelClass = travelClass.toLowerCase(java.util.Locale.ROOT);
        }
        if (attendees != null && attendees < 1) {
            throw new IllegalArgumentException("attendees must be at least 1");
        }
        if (nights != null && nights < 1) {
            throw new IllegalArgumentException("nights must be at least 1");
        }
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.strip();
    }

    private static String normalizeBlankToNull(String value) {
        if (value == null) {
            return null;
        }
        String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped;
    }
}
