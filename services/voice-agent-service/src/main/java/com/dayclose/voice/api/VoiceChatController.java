package com.dayclose.voice.api;

import com.dayclose.voice.agent.LocalCallService;
import com.dayclose.voice.agent.OllamaProductResolver;
import com.dayclose.voice.domain.CallSession;
import com.dayclose.voice.domain.CallState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@org.springframework.context.annotation.Profile("demo")
@RequestMapping("/v1/voice")
public class VoiceChatController {
    private static final Logger log = LoggerFactory.getLogger(VoiceChatController.class);
    private static final UUID DEMO_TENANT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private final LocalCallService local;
    private final String mode;
    private final OllamaProductResolver resolver;
    private final Map<UUID, SessionData> sessions = new ConcurrentHashMap<>();

    public VoiceChatController(LocalCallService local, OllamaProductResolver resolver,
                               @Value("${dayclose.mode:demo}") String mode) {
        if (!Set.of("demo", "ollama").contains(mode)) throw new IllegalArgumentException("Use demo or ollama in the demo profile");
        this.local = local;
        this.mode = mode;
        this.resolver = resolver;
    }

    @PostMapping("/chat")
    public ResponseEntity<?> chat(@RequestBody ChatRequest request) {
        if (request.message() == null || request.message().isBlank() || request.message().length() > 1000) {
            return ResponseEntity.badRequest().body(Map.of("error", "Enter a message of 1 to 1000 characters."));
        }
        SessionData data;
        if (request.sessionId() == null) {
            synchronized (sessions) {
                long now = System.currentTimeMillis();
                sessions.entrySet().removeIf(entry -> now - entry.getValue().lastSeen > 1800000);
                if (sessions.size() >= 500) return ResponseEntity.status(503).body(Map.of("error", "Too many active calls."));
                UUID id = UUID.randomUUID();
                data = new SessionData(new CallSession(id, DEMO_TENANT, null, "inbound", CallState.ACTIVE,
                    "en", Instant.now(), null, 0, null));
                sessions.put(id, data);
            }
        } else {
            data = sessions.get(request.sessionId());
            if (data == null) return ResponseEntity.status(404).body(Map.of("error", "Call ended. Start a new call."));
        }
        synchronized (data) {
            if (sessions.get(data.session.id()) != data) return ResponseEntity.status(404).body(Map.of("error", "Call ended. Start a new call."));
            if (System.currentTimeMillis() - data.lastSeen > 1800000) {
                sessions.remove(data.session.id(), data);
                return ResponseEntity.status(404).body(Map.of("error", "Call expired. Start a new call."));
            }
            data.lastSeen = System.currentTimeMillis();
            if (data.turns >= 50) return ResponseEntity.status(409).body(Map.of("error", "Call limit reached. Start a new call."));
            try {
                String reply;
                boolean usedLocalModel = false;
                reply = local.reply(data.context, request.message());
                if (mode.equals("ollama") && reply.equals(LocalCallService.PRODUCT_PROMPT)) {
                    var product = resolver.resolve(request.message());
                    if (product.isPresent()) {
                        reply = local.reply(data.context, "Check stock for " + product.get());
                        usedLocalModel = true;
                    }
                }
                data.turns++;
                return ResponseEntity.ok(new ChatResponse(data.session.id(), reply, mode, usedLocalModel));
            } catch (Exception e) {
                if (request.sessionId() == null) sessions.remove(data.session.id(), data);
                log.warn("Could not process voice turn ({})", e.getClass().getSimpleName());
                return ResponseEntity.status(503).body(Map.of("error", "The call backend could not process this message. Try again."));
            }
        }
    }

    @DeleteMapping("/session/{id}")
    public ResponseEntity<Void> clearSession(@PathVariable UUID id) {
        var data = sessions.get(id);
        if (data != null) synchronized (data) { sessions.remove(id, data); }
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "UP", "service", "voice-agent", "mode", mode);
    }

    private static final class SessionData {
        final CallSession session;
        final LocalCallService.Context context = new LocalCallService.Context();
        volatile long lastSeen = System.currentTimeMillis();
        int turns;
        SessionData(CallSession session) { this.session = session; }
    }
    public record ChatRequest(UUID sessionId, String message) {}
    public record ChatResponse(UUID sessionId, String reply, String mode, boolean usedLocalModel) {}
}
