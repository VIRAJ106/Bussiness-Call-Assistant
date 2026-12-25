package com.dayclose.inventory.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ReservationTest {
    private static final Instant DEADLINE = Instant.parse("2026-01-01T12:00:00Z");

    private static Reservation reservation() {
        return new Reservation(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), 2, "test-customer", "held", DEADLINE);
    }

    @Test
    void remainsValidImmediatelyBeforeDeadline() {
        assertFalse(reservation().isExpiredAt(DEADLINE.minusNanos(1)));
    }

    @Test
    void expiresExactlyAtDeadlineJustLikeDatabase() {
        assertTrue(reservation().isExpiredAt(DEADLINE));
    }

    @Test
    void remainsExpiredAfterDeadline() {
        assertTrue(reservation().isExpiredAt(DEADLINE.plusNanos(1)));
    }
}
