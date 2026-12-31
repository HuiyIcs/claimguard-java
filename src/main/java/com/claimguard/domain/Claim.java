package com.claimguard.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public record Claim(
        String claimId,
        String employeeId,
        String department,
        LocalDate submittedDate,
        List<ClaimItem> items,
        String notes
) {
    public Claim {
        claimId = requireText(claimId, "claimId");
        employeeId = requireText(employeeId, "employeeId");
        department = requireText(department, "department");
        if (submittedDate == null) {
            throw new IllegalArgumentException("submittedDate must not be null");
        }
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("items must not be empty");
        }
        List<ClaimItem> copied = new ArrayList<>(items.size());
        Set<String> itemIds = new HashSet<>();
        for (ClaimItem item : items) {
            if (item == null) {
                throw new IllegalArgumentException("item must not be null");
            }
            if (!itemIds.add(item.itemId())) {
                throw new IllegalArgumentException("item_id values must be unique within a claim");
            }
            copied.add(item);
        }
        items = List.copyOf(copied);
        notes = notes == null ? "" : notes;
    }

    public BigDecimal totalAmount() {
        BigDecimal total = BigDecimal.ZERO;
        for (ClaimItem item : items) {
            total = total.add(item.amount());
        }
        return total;
    }

    public List<String> receiptIds() {
        return items.stream()
                .map(ClaimItem::receiptId)
                .filter(id -> id != null)
                .toList();
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.strip();
    }
}
