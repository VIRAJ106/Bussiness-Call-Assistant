package com.dayclose.inventory.service;

import com.dayclose.events.Outbox;
import com.dayclose.events.EventTypes;
import com.dayclose.events.inventory.ReservationCommittedPayload;
import com.dayclose.events.inventory.ReservationCreatedPayload;
import com.dayclose.events.inventory.ReservationReleasedPayload;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

/**
 * Publishes events to the outbox for eventual publishing to RabbitMQ.
 * This ensures transactional event publishing (ADR-0003).
 */
@Service
public class EventPublisher {

    private final Outbox outbox;

    public EventPublisher(Outbox outbox) {
        this.outbox = outbox;
    }

    /**
     * Publishes a reservation created event.
     */
    public void publishReservationCreated(
            UUID tenantId,
            UUID reservationId,
            UUID commitmentId,
            UUID itemId,
            UUID locationId,
            int qty,
            String customerRef,
            Instant expiresAt) {

        ReservationCreatedPayload payload = new ReservationCreatedPayload(
                reservationId, commitmentId, itemId, locationId, qty, customerRef, expiresAt
        );

        outbox.append(EventTypes.RESERVATION_CREATED, tenantId, commitmentId, reservationId, payload);
    }

    /**
     * Publishes a reservation committed event.
     */
    public void publishReservationCommitted(
            UUID tenantId,
            UUID reservationId,
            UUID commitmentId,
            UUID itemId,
            UUID locationId,
            int qty) {

        ReservationCommittedPayload payload = new ReservationCommittedPayload(
                reservationId, commitmentId, itemId, locationId, qty
        );

        outbox.append(EventTypes.RESERVATION_COMMITTED, tenantId, commitmentId, reservationId, payload);
    }

    /**
     * Publishes a reservation released event.
     */
    public void publishReservationReleased(
            UUID tenantId,
            UUID reservationId,
            UUID commitmentId,
            UUID itemId,
            UUID locationId,
            int qty,
            String reason) {

        ReservationReleasedPayload payload = new ReservationReleasedPayload(
                reservationId, commitmentId, itemId, locationId, qty, reason
        );

        outbox.append(EventTypes.RESERVATION_RELEASED, tenantId, commitmentId, reservationId, payload);
    }

}
