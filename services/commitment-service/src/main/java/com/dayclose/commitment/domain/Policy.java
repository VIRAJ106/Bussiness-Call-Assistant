package com.dayclose.commitment.domain;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import com.fasterxml.jackson.databind.JsonNode;

/** The first enabled matching rule wins. Invalid persisted rules fail closed. */
public record Policy(UUID id, String name, int priority, boolean enabled, JsonNode conditions, String action) {
    public static final String AUTO = "auto_approve";
    public static final String MANUAL = "require_approval";
    private static final Set<String> KEYS = Set.of("type", "max_total_paise", "max_quantity");

    public boolean valid() {
        if (conditions == null || !conditions.isObject() || conditions.isEmpty()) return false;
        for (var fields = conditions.fieldNames(); fields.hasNext();) {
            String key = fields.next();
            if (!KEYS.contains(key)) return false;
            var value = conditions.get(key);
            if (key.equals("type")) {
                if (!value.isTextual() || !Set.of("order", "discount", "reorder").contains(value.textValue())) return false;
            } else if (!value.isIntegralNumber() || !value.canConvertToInt() || value.asInt() < 0) return false;
        }
        if (MANUAL.equals(action)) return true;
        return AUTO.equals(action) && "order".equals(conditions.path("type").asText())
                && conditions.has("max_total_paise") && conditions.has("max_quantity");
    }

    public static Policy match(List<Policy> ordered, CommitmentType type, int total, int quantity) {
        for (var rule : ordered) {
            if (!rule.enabled) continue;
            if (!rule.valid()) return null;
            var c = rule.conditions;
            if (c.has("type") && !type.toDbValue().equals(c.get("type").asText())) continue;
            if (total <= c.path("max_total_paise").asInt(Integer.MAX_VALUE)
                    && quantity <= c.path("max_quantity").asInt(Integer.MAX_VALUE)) return rule;
        }
        return null;
    }
}
