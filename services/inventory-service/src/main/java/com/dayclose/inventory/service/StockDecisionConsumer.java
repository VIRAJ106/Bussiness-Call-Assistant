package com.dayclose.inventory.service;

import com.dayclose.events.*;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import static com.dayclose.events.EventTypes.*;

@Service
public class StockDecisionConsumer {
    private final JdbcClient db;
    private final Inbox inbox;
    private final Outbox outbox;
    private final ReservationService reservations;

    public StockDecisionConsumer(JdbcClient db, Inbox inbox, Outbox outbox, ReservationService reservations) {
        this.db = db;
        this.inbox = inbox;
        this.outbox = outbox;
        this.reservations = reservations;
    }

    @RabbitListener(queues = RabbitTopology.STOCK)
    @Transactional
    public void process(Message message) {
        inbox.consume(message, Set.of(COMMITMENT_APPROVED, COMMITMENT_REJECTED), this::apply);
    }

    private void apply(DayCloseEvent event) {
        var decision = EventSerializer.deserializePayload(event, Workflow.Decision.class);
        var tenant = event.tenantId();
        var order = event.correlationId();
        // Lock all lines in a stable order. No sale occurs unless the entire set still matches.
        var holds = db.sql("""
                SELECT r.id, r.item_id, r.location_id, r.qty, r.customer_ref, r.state,
                       r.expires_at > now() AND i.active AND i.currency = 'INR' AS valid, i.price_paise
                  FROM reservations r JOIN items i ON i.id = r.item_id AND i.tenant_id = r.tenant_id
                 WHERE r.tenant_id = ? AND r.commitment_id = ?
                 ORDER BY r.item_id, r.location_id FOR UPDATE OF r FOR SHARE OF i
                """).params(tenant, order).query((rs, row) -> new Hold(
                        new Workflow.Line(rs.getObject("id", UUID.class), rs.getObject("item_id", UUID.class),
                                rs.getObject("location_id", UUID.class), rs.getInt("qty"), rs.getInt("price_paise")),
                        rs.getString("customer_ref"), rs.getString("state"), rs.getBoolean("valid"))).list();
        boolean approved = COMMITMENT_APPROVED.equals(event.type());
        boolean commit = approved && !holds.isEmpty() && holds.size() == decision.lines().size()
                && holds.stream().allMatch(h -> h.valid && "held".equals(h.state)
                        && Objects.equals(h.customer, decision.customerRef()) && decision.lines().contains(h.line));
        for (var hold : holds) {
            if (!"held".equals(hold.state)) continue;
            UUID id = hold.line.reservationId();
            if (commit) reservations.commitReservation(tenant, id, "workflow");
            else reservations.releaseReservation(tenant, id, "workflow");
        }
        String reason = !approved ? "Declined by owner" : commit ? "Approved" : "Reservation expired or details changed";
        outbox.append(STOCK_RESOLVED, tenant, order, event.eventId(), new Workflow.Resolution(commit, reason));
    }

    private record Hold(Workflow.Line line, String customer, String state, boolean valid) {}
}
