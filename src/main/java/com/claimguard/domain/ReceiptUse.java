package com.claimguard.domain;

import java.util.List;

/** The only historical fields used by the duplicate receipt rule. */
public record ReceiptUse(String receiptId, String claimId) {

    // Offline fixtures contain claims, while the online workflow loads matching rows directly.
    public static List<ReceiptUse> fromClaims(List<Claim> claims) {
        if (claims == null) return List.of();
        return claims.stream()
                .flatMap(claim -> claim.receiptIds().stream()
                        .map(receipt -> new ReceiptUse(receipt, claim.claimId())))
                .toList();
    }
}
