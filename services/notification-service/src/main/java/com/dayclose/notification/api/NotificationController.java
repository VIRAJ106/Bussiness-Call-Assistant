package com.dayclose.notification.api;

import com.dayclose.notification.domain.*;
import com.dayclose.notification.infra.NotificationRepository;
import com.dayclose.notification.service.NotificationService;
import com.dayclose.notification.service.SmsProvider;
import com.dayclose.web.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/v1/notifications")
public class NotificationController {
    private final NotificationRepository repository;
    private final NotificationService service;
    private final SmsProvider provider;

    public NotificationController(NotificationRepository repository, NotificationService service, SmsProvider provider) {
        this.repository = repository;
        this.service = service;
        this.provider = provider;
    }

    public record Request(@NotBlank @Size(max=128) String recipient, @NotNull NotificationChannel channel,
                          @NotBlank String templateId, @NotNull Map<String, Object> data,
                          @Min(1) @Max(10) Integer priority, Instant scheduledAt) {}

    public record History(boolean mock, List<Notification> notifications) {}

    @GetMapping
    public History list() {
        TenantContext.requireOwner();
        return new History(!provider.isConfigured(), repository.list(TenantContext.require()));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, Long> schedule(@Valid @RequestBody Request request) {
        TenantContext.requireOwner();
        if (request.channel() != NotificationChannel.SMS && request.channel() != NotificationChannel.WHATSAPP) {
            throw new IllegalArgumentException("Choose SMS or WHATSAPP");
        }
        return Map.of("id", service.sendNotification(TenantContext.require(), request.recipient(), request.channel(),
                request.templateId(), request.data(), request.priority() == null ? 5 : request.priority(),
                request.scheduledAt() == null ? Instant.now() : request.scheduledAt()));
    }
}
