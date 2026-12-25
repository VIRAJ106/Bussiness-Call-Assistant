package com.dayclose.notification.service;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TemplateRendererTest {
    private final TemplateRenderer renderer = new TemplateRenderer();

    @Test
    void substitutesRepeatedVariablesAndTrimsVariableNames() {
        assertEquals("Order A17 for Sam; reference A17.",
                renderer.render("Order {{id}} for {{ name }}; reference {{id}}.",
                        Map.of("id", "A17", "name", "Sam")));
    }

    @Test
    void preservesLiteralDollarSignsAndBackslashesInValues() {
        assertEquals("Price: $5; path: C:\\orders",
                renderer.render("Price: {{price}}; path: {{path}}",
                        Map.of("price", "$5", "path", "C:\\orders")));
    }

    @Test
    void handlesMissingNullAndNumericValues() {
        Map<String, Object> values = new HashMap<>();
        values.put("quantity", 3);
        values.put("optional", null);
        assertEquals("3 /  / ", renderer.render("{{quantity}} / {{optional}} / {{missing}}", values));
    }

    @Test
    void leavesPlainTextAndNullInputsUnchanged() {
        assertEquals("No variables", renderer.render("No variables", Map.of()));
        assertNull(renderer.render(null, Map.of()));
        assertEquals("{{id}}", renderer.render("{{id}}", null));
    }
}
