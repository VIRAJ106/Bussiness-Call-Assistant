package com.dayclose.notification.service;

import com.dayclose.notification.infra.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Background worker that sends pending notifications.
 */
@Service
@ConditionalOnProperty(name = "dayclose.notification.worker.enabled", havingValue = "true", matchIfMissing = true)
public class NotificationWorker {

    private static final Logger log = LoggerFactory.getLogger(NotificationWorker.class);

    private final NotificationRepository notificationRepository;
    private final SmsProvider smsProvider;

    public NotificationWorker(NotificationRepository notificationRepository,
                             SmsProvider smsProvider) {
        this.notificationRepository = notificationRepository;
        this.smsProvider = smsProvider;
    }

    @Scheduled(fixedDelayString = "${dayclose.notification.poll-interval-ms:1000}")
    public void processNotifications() {
        for (int i = 0; i < 10; i++) {
            var claim = UUID.randomUUID();
            var pending = notificationRepository.claim(claim);
            if (pending.isEmpty()) return;
            var notification = pending.get();
            boolean sent = false;
            try {
                sent = switch (notification.channel()) {
                    case SMS -> smsProvider.send(notification.recipient(), notification.messageBody());
                    case WHATSAPP -> smsProvider.sendWhatsApp(notification.recipient(), notification.messageBody());
                    default -> false;
                };
            } catch (RuntimeException e) {
                log.warn("Notification {} provider error {}", notification.id(), e.getClass().getSimpleName());
            }
            notificationRepository.finish(claim, notification.id(), sent);
        }
    }
}
