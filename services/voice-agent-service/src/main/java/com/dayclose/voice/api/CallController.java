package com.dayclose.voice.api;

import com.dayclose.voice.agent.LiveAgent;
import com.dayclose.voice.domain.CallState;
import com.dayclose.voice.infra.CallSessionRepository;
import com.dayclose.web.TenantContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.UUID;

@RestController
@Profile("live")
@RequestMapping({"/v1/calls", "/v1/voice"})
public class CallController {
    private final CallSessionRepository sessions;
    private final LiveAgent agent;
    private final JdbcClient db;
    private final ObjectMapper mapper;

    public CallController(CallSessionRepository sessions, LiveAgent agent, JdbcClient db, ObjectMapper mapper) {
        this.sessions = sessions;
        this.agent = agent;
        this.db = db;
        this.mapper = mapper;
    }

    public record Chat(UUID sessionId, @NotBlank @Size(max=1000) String message, @Size(max=128) String customerRef) {}
    public record Response(UUID sessionId, String reply, UUID commitmentId, String mode) {}
    private record Session(String customer, String context, int turns) {}

    @GetMapping("/health")
    public Map<String, String> health() {
        TenantContext.require();
        return Map.of("mode", "live", "status", "UP");
    }

    @PostMapping("/chat")
    @Transactional(rollbackFor = Exception.class)
    public Response chat(@RequestBody @Valid Chat request) throws JsonProcessingException {
        var tenant = TenantContext.require();
        var id = request.sessionId();
        if (id == null) {
            id = sessions.create(tenant, request.customerRef(), "inbound", "en-IN").id();
            sessions.updateState(id, CallState.ACTIVE);
        }
        var session = db.sql("""
                SELECT caller_id, metadata, (SELECT count(*) FROM turns WHERE session_id = c.id) AS turns
                FROM call_sessions c WHERE tenant_id = ? AND id = ? AND state = 'active'
                    AND started_at > now() - interval '30 minutes' FOR UPDATE
                """).params(tenant, id).query((rs, row) -> new Session(rs.getString(1), rs.getString(2),
                        rs.getInt(3))).optional().orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND, "Unknown or expired call"));
        if (session.turns() >= 100) throw new ResponseStatusException(HttpStatus.CONFLICT, "Call limit reached");
        var previous = session.context() == null ? new LiveAgent.Context(null, null)
                : mapper.readValue(session.context(), LiveAgent.Context.class);
        LiveAgent.Reply answer;
        try {
            answer = agent.respond(tenant, session.customer(), request.message(), previous);
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Could not verify the request. Retry in this call.");
        }
        db.sql("UPDATE call_sessions SET metadata = CAST(? AS jsonb) WHERE id = ? AND tenant_id = ?")
                .params(mapper.writeValueAsString(answer.context()), id, tenant).update();
        db.sql("""
                INSERT INTO turns(session_id, speaker, transcript) VALUES (?, 'customer', ?), (?, 'agent', ?)
                """).params(id, request.message(), id, answer.reply()).update();
        db.sql("""
                INSERT INTO tool_calls(session_id, tool_name, arguments, result, status)
                VALUES (?, ?, '{}', CAST(? AS jsonb), 'success')
                """).params(id, answer.tool(), mapper.writeValueAsString(answer.commitmentId())).update();
        return new Response(id, answer.reply(), answer.commitmentId(), "live");
    }

    @DeleteMapping("/session/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void end(@PathVariable UUID id) {
        db.sql("""
                UPDATE call_sessions SET state = 'completed', metadata = NULL, ended_at = now(),
                    duration_seconds = EXTRACT(EPOCH FROM (now() - started_at))::int
                WHERE id = ? AND tenant_id = ? AND state = 'active'
                """).params(id, TenantContext.require()).update();
    }
}
