package com.dayclose.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class Outbox {
    private static final Logger log = LoggerFactory.getLogger(Outbox.class);
    private static final ObjectMapper JSON = EventSerializer.objectMapper();
    private final JdbcClient db;
    private final RabbitTemplate rabbit;
    private final String producer;
    private final boolean enabled;

    public Outbox(JdbcClient db, RabbitTemplate rabbit, @Value("${spring.application.name}") String producer,
                  @Value("${dayclose.outbox.relay.enabled:true}") boolean enabled) {
        this.db = db;
        this.rabbit = rabbit;
        // Reservation facts are optional broadcasts. Workflow messages must have a bound queue.
        rabbit.setMandatoryExpressionString("messageProperties.headers['requiredRoute'] == true");
        this.producer = producer;
        this.enabled = enabled;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(String type, UUID tenant, UUID commitment, UUID cause, Object payload) {
        var event = DayCloseEvent.create(type, 1, tenant, commitment, cause, producer, payload);
        db.sql("""
                INSERT INTO outbox(event_id, event_type, tenant_id, correlation_id, causation_id, payload, occurred_at)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb) -> 'payload', ?)
                """).params(event.eventId(), type, tenant, commitment, cause,
                        EventSerializer.serialize(event), Timestamp.from(event.occurredAt())).update();
    }

    @Scheduled(fixedDelayString = "${dayclose.outbox.poll-interval-ms:500}")
    @Transactional
    public void publish() {
        if (!enabled) return;
        var events = db.sql("""
                SELECT * FROM outbox WHERE NOT published
                ORDER BY id LIMIT 50 FOR UPDATE SKIP LOCKED
                """).query((rs, row) -> new DayCloseEvent(
                    rs.getObject("event_id", UUID.class), rs.getString("event_type"), rs.getInt("version"),
                    rs.getTimestamp("occurred_at").toInstant(), rs.getObject("tenant_id", UUID.class),
                    rs.getObject("correlation_id", UUID.class), rs.getObject("causation_id", UUID.class),
                    producer, rs.getString("payload"))).list();
        for (var event : events) {
            try {
                var body = JSON.readTree((String) event.payload());
                var envelope = new DayCloseEvent(event.eventId(), event.type(), event.version(), event.occurredAt(),
                        event.tenantId(), event.correlationId(), event.causationId(), producer, body);
                var properties = new MessageProperties();
                properties.setHeader("requiredRoute", !event.type().startsWith("inventory.reservation."));
                properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
                var message = new Message(EventSerializer.serialize(envelope).getBytes(StandardCharsets.UTF_8), properties);
                var correlation = new CorrelationData();
                rabbit.send(EventTypes.EXCHANGE, event.type(), message, correlation);
                var confirm = correlation.getFuture().get(5, TimeUnit.SECONDS);
                if (!confirm.isAck() || correlation.getReturned() != null) {
                    throw new IllegalStateException("Broker did not accept or route event");
                }
            } catch (Exception failure) {
                if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
                log.warn("Retrying outbox event {} after {}", event.eventId(), failure.getClass().getSimpleName());
                db.sql("UPDATE outbox SET retry_count = retry_count + 1 WHERE event_id = ?")
                        .param(event.eventId()).update();
                break;
            }
            db.sql("UPDATE outbox SET published = true, published_at = now() WHERE event_id = ?")
                    .param(event.eventId()).update();
        }
    }
}
