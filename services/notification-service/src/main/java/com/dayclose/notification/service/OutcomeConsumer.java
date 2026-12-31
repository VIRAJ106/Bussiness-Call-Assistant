package com.dayclose.notification.service;

import com.dayclose.events.*;
import com.dayclose.notification.domain.NotificationChannel;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import static com.dayclose.events.EventTypes.*;

@Service
public class OutcomeConsumer {
    private final Inbox inbox;
    private final NotificationService notifications;

    public OutcomeConsumer(Inbox inbox, NotificationService notifications) {
        this.inbox = inbox;
        this.notifications = notifications;
    }

    @RabbitListener(queues = RabbitTopology.NOTICES)
    @Transactional
    public void notifyCustomer(Message message) {
        inbox.consume(message, Set.of(COMMITMENT_COMMITTED, COMMITMENT_DECLINED, COMMITMENT_FAILED), event -> {
            var notice = EventSerializer.deserializePayload(event, Workflow.Notice.class);
            if (notice.customerRef() == null || notice.customerRef().isBlank()) return;
            String template = switch (event.type()) {
                case COMMITMENT_COMMITTED -> "commitment_approved";
                case COMMITMENT_DECLINED -> "commitment_rejected";
                default -> "commitment_failed";
            };
            notifications.sendNotification(event.tenantId(), notice.customerRef(), NotificationChannel.SMS,
                    template, Map.of("customer_name", "there", "item_count", notice.itemCount(),
                            "total", BigDecimal.valueOf(notice.totalPaise(), 2).toPlainString(),
                            "reason", notice.reason(), "commitment_id", event.correlationId()));
        });
    }
}
