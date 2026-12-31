package com.claimguard.rules;

import com.claimguard.domain.Action;
import com.claimguard.domain.Category;
import com.claimguard.domain.Claim;
import com.claimguard.domain.ClaimItem;
import com.claimguard.domain.Finding;
import com.claimguard.domain.MaterialRequest;
import com.claimguard.domain.ReviewRecommendation;
import com.claimguard.domain.RuleEvaluation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class MaterialRequests {
    private MaterialRequests() {}

    // Rules take precedence when both sources ask for the same field.
    static List<MaterialRequest> collect(RuleEvaluation rules, Claim claim, ReviewRecommendation model) {
        var requests = new LinkedHashMap<String, MaterialRequest>();
        for (Finding f : rules.findings()) {
            if (f.action() != Action.NEEDS_INFO || f.itemId() == null) continue;
            String field = switch (f.code()) {
                case "missing_receipt" -> "receipt_id";
                case "missing_field" -> (String) f.details().get("field");
                default -> null;
            };
            if (field != null) requests.put(f.itemId() + ":" + field, new MaterialRequest(f.itemId(), field, "rule"));
        }
        if (claim != null && model != null && model.suggestedAction() == Action.NEEDS_INFO) {
            for (String token : model.missingInfo()) addModelRequest(requests, claim, token.strip());
        }
        return List.copyOf(requests.values());
    }

    private static void addModelRequest(Map<String, MaterialRequest> requests, Claim claim, String token) {
        int split = token.lastIndexOf(':');
        if (split < 0 && claim.items().size() != 1) return;
        String id = split < 0 ? claim.items().get(0).itemId() : token.substring(0, split).strip();
        String name = token.substring(split + 1).strip();
        String field = switch (name) {
            case "业务用途", "业务目的" -> "business_purpose";
            case "消费描述" -> "description";
            case "票据编号", "收据编号", "发票编号" -> "receipt_id";
            case "住宿晚数" -> "nights";
            case "用餐人数" -> "attendees";
            case "客户名称" -> "client_name";
            case "交通席别" -> "travel_class";
            default -> name;
        };
        for (ClaimItem item : claim.items()) {
            if (item.itemId().equals(id) && missing(item, field)) {
                requests.putIfAbsent(id + ":" + field, new MaterialRequest(id, field, "model"));
                return;
            }
        }
    }

    private static boolean missing(ClaimItem item, String field) {
        return switch (field) {
            case "receipt_id" -> item.receiptId() == null;
            case "description" -> item.description().isBlank();
            case "business_purpose" -> item.businessPurpose() == null;
            case "attendees" -> (item.category() == Category.MEAL || item.category() == Category.CLIENT_ENTERTAINMENT)
                    && item.attendees() == null;
            case "nights" -> item.category() == Category.HOTEL && item.nights() == null;
            case "client_name" -> item.category() == Category.CLIENT_ENTERTAINMENT && item.clientName() == null;
            case "travel_class" -> item.category() == Category.TRANSPORT && item.travelClass() == null;
            default -> false;
        };
    }
}
