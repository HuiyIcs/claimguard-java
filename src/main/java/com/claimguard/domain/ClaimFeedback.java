package com.claimguard.domain;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Public view of the current submission round. Never expose the internal audit payload. */
public record ClaimFeedback(String comment, List<String> requirements, List<MaterialRequest> materials) {

    public static ClaimFeedback from(ClaimStatus status, List<AuditEvent> events) {
        String comment = "";
        Map<String, Object> route = Map.of();
        for (var event : events) {
            switch (event.eventType()) {
                case "claim_resubmitted" -> {
                    comment = "";
                    route = Map.of();
                }
                case "human_decision" -> comment = String.valueOf(event.payload().getOrDefault("comment", ""));
                case "route_decided" -> route = event.payload();
            }
        }
        if (status != ClaimStatus.NEEDS_INFO) return new ClaimFeedback(comment, List.of(), List.of());

        var requirements = new LinkedHashSet<String>();
        var materials = new ArrayList<MaterialRequest>();
        if (route.get("materials") instanceof List<?> requests) {
            for (var entry : requests) {
                if (!(entry instanceof Map<?, ?> m) || !(m.get("item_id") instanceof String item)
                        || !(m.get("field") instanceof String field) || !(m.get("source") instanceof String source)) {
                    continue;
                }
                // If a human made the return decision, do not publish unconfirmed model suggestions.
                if ("model".equals(source) && !"needs_info".equals(route.get("action"))) continue;
                var material = new MaterialRequest(item, field, source);
                materials.add(material);
                requirements.add(material.message());
            }
        } else if (route.get("findings") instanceof List<?> findings) {
            // Older audit events lack field identifiers. Keep their original rule explanations.
            for (var entry : findings) {
                if (entry instanceof Map<?, ?> f && "rule".equals(f.get("source"))
                        && "needs_info".equals(f.get("action")) && f.get("message") instanceof String message) {
                    requirements.add(message);
                }
            }
        }
        if (comment.isBlank() && requirements.isEmpty()) {
            requirements.add("此单未记录具体补件要求，请向财务核实后再提交。");
        }
        return new ClaimFeedback(comment, List.copyOf(requirements), List.copyOf(materials));
    }
}
