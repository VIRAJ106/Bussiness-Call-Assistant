package com.dayclose.voice.agent;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class LiveAgentTest {
    private final LiveAgent.Product phone = new LiveAgent.Product(UUID.randomUUID(), "Phone 12", "PH-12", 200, true, "INR");

    @Test
    void quantitiesIgnoreProductNumbersAndRejectAmbiguity() {
        assertEquals(2, LiveAgent.quantity("hold two phone 12", phone));
        assertEquals(1, LiveAgent.quantity("reserve ph-12", phone));
        assertEquals(0, LiveAgent.quantity("hold -3 phone 12", phone));
        assertEquals(0, LiveAgent.quantity("hold 1.5 phone 12", phone));
        assertEquals(0, LiveAgent.quantity("hold 2 or 3", phone));
        assertEquals(0, LiveAgent.quantity("hold 99999999999999999", phone));
    }

    @Test
    void exactMatchesUseWordBoundaries() {
        assertTrue(LiveAgent.mentions("is ph-12 available?", "PH-12"));
        assertFalse(LiveAgent.mentions("headphone 12", "Phone 12"));
        assertFalse(LiveAgent.mentions("phone 123", "Phone 12"));
    }
}
