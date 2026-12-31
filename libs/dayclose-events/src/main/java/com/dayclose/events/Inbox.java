package com.dayclose.events;

import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.function.Consumer;

public class Inbox {
    private final JdbcClient db;

    public Inbox(JdbcClient db) {
        this.db = db;
    }

    /** Deduplication and every consumer write must commit or roll back together. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void consume(Message message, Set<String> accepted, Consumer<DayCloseEvent> handler) {
        var event = EventSerializer.deserialize(new String(message.getBody(), StandardCharsets.UTF_8));
        if (event.version() != 1 || !accepted.contains(event.type()) || event.tenantId() == null
                || event.correlationId() == null || event.eventId() == null) {
            throw new AmqpRejectAndDontRequeueException("Invalid workflow envelope");
        }
        int inserted = db.sql("""
                INSERT INTO inbox(event_id, event_type, tenant_id) VALUES (?, ?, ?)
                ON CONFLICT (event_id) DO NOTHING
                """).params(event.eventId(), event.type(), event.tenantId()).update();
        if (inserted == 1) handler.accept(event);
    }
}
