package com.claimguard.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Map;

/** Employee-facing text is always rendered from an allowed field, never from model prose. */
public record MaterialRequest(@JsonProperty("item_id") String itemId, String field, String source) {
    private static final Map<String, String> INSTRUCTIONS = Map.of(
            "receipt_id", "填写发票或收据编号，并核对原始票据。",
            "attendees", "填写实际用餐人数，用于核算人均费用。",
            "nights", "填写实际住宿晚数，用于核算每晚费用。",
            "client_name", "填写招待的客户或单位名称。",
            "business_purpose", "补充业务用途，说明这笔费用用于哪个项目或哪项工作。",
            "description", "补充消费描述，写明商品、服务内容或具体行程。",
            "travel_class", "选择本次出行的实际交通席别。"
    );

    public MaterialRequest {
        if (itemId == null || itemId.isBlank() || field == null || !INSTRUCTIONS.containsKey(field)
                || !("rule".equals(source) || "model".equals(source))) {
            throw new IllegalArgumentException("invalid material request");
        }
    }

    @JsonProperty("message")
    public String message() {
        return "明细 " + itemId + " · " + INSTRUCTIONS.get(field);
    }
}
