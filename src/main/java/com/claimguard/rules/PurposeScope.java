package com.claimguard.rules;

import com.claimguard.domain.Action;
import com.claimguard.domain.ClaimItem;
import com.claimguard.domain.Finding;
import com.claimguard.domain.Severity;

import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/** Compare explicit named recipients of the same kind within one line only. */
final class PurposeScope {
    private static final String UNIT = "([\\p{IsHan}A-Za-z0-9_-]{1,24}?)(办公室|分公司|项目组|团队|门店|校区|分部)";
    private static final Pattern LIMIT = Pattern.compile("(?<![不非])(?:仅供|专供|仅限于?|只供)\\s*" + UNIT);
    private static final Pattern DELIVERY = Pattern.compile(
            "(?<![未不无非])(?:配发|发放|配送|交付|分配|寄送|送达|发往)(?:到|至|给)?\\s*" + UNIT);

    private PurposeScope() {}

    static Optional<Finding> check(ClaimItem item) {
        if (item.businessPurpose() == null || item.description().isBlank()) return Optional.empty();
        var limit = LIMIT.matcher(item.businessPurpose());
        if (!limit.find()) return Optional.empty();
        String recipient = limit.group(1);
        String kind = limit.group(2);
        if (limit.find()) return Optional.empty();
        var delivery = DELIVERY.matcher(item.description());
        while (delivery.find()) {
            String destination = delivery.group(1);
            if (!kind.equals(delivery.group(2)) || recipient.equalsIgnoreCase(destination)) continue;
            return Optional.of(Finding.of("recipient_scope_mismatch",
                    "明细 " + item.itemId() + " 限定给“" + recipient + kind
                            + "”，描述中的去向为“" + destination + kind + "”，请核实实际使用单位。",
                    Severity.MEDIUM, Action.HUMAN_REVIEW, null, item.itemId(),
                    Map.of("limited_to", recipient + kind, "destination", destination + kind)));
        }
        return Optional.empty();
    }
}
