package com.dayclose.commitment.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class PolicyTest {
    private final ObjectMapper json = new ObjectMapper();
    private final Policy auto = new Policy(UUID.randomUUID(), "Small", 1, true,
            json.createObjectNode().put("type", "order").put("max_total_paise", 200).put("max_quantity", 2),
            Policy.AUTO);

    @Test
    void limitsAreInclusiveAndBothMustHold() {
        var rules = List.of(auto);
        assertEquals(auto, Policy.match(rules, CommitmentType.ORDER, 200, 2));
        assertNull(Policy.match(rules, CommitmentType.ORDER, 201, 1));
        assertNull(Policy.match(rules, CommitmentType.ORDER, 100, 3));
        assertNull(Policy.match(rules, CommitmentType.DISCOUNT, 100, 1));
        assertNull(Policy.match(List.of(), CommitmentType.ORDER, 100, 1));
    }

    @Test
    void malformedOrIncompleteRulesCannotGrantApproval() throws Exception {
        for (String conditions : List.of("{}", "{\"type\":\"order\"}",
                "{\"type\":\"order\",\"max_quantity\":1,\"max_total_paise\":\"100\"}",
                "{\"type\":\"order\",\"max_quantity\":1,\"max_total_paise\":100,\"trusted\":true}")) {
            var bad = new Policy(UUID.randomUUID(), "Bad", 2, true, json.readTree(conditions), Policy.AUTO);
            assertFalse(bad.valid());
            assertNull(Policy.match(List.of(bad, auto), CommitmentType.ORDER, 100, 1));
        }
    }

    @Test
    void disabledRulesAreSkippedAndFirstMatchWins() {
        var review = new Policy(UUID.randomUUID(), "Review", 2, true,
                json.createObjectNode().put("type", "order"), Policy.MANUAL);
        var disabled = new Policy(review.id(), review.name(), 2, false, review.conditions(), review.action());
        assertEquals(review, Policy.match(List.of(review, auto), CommitmentType.ORDER, 150, 1));
        assertEquals(auto, Policy.match(List.of(disabled, auto), CommitmentType.ORDER, 150, 1));
    }
}
