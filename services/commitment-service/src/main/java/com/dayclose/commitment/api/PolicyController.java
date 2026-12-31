package com.dayclose.commitment.api;

import com.dayclose.commitment.domain.Policy;
import com.dayclose.commitment.infra.PolicyRepository;
import com.dayclose.web.TenantContext;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/v1/policies")
public class PolicyController {
    private final PolicyRepository policies;

    public PolicyController(PolicyRepository policies) {
        this.policies = policies;
    }

    public record Rule(@NotBlank @Size(max=120) String name, int priority, @NotNull Boolean enabled,
                       @NotNull JsonNode conditions, @NotBlank String action) {}

    @GetMapping
    public List<Policy> list() {
        TenantContext.requireOwner();
        return policies.list(TenantContext.require());
    }

    @PutMapping("/{id}")
    public Policy save(@PathVariable UUID id, @Valid @RequestBody Rule request) {
        TenantContext.requireOwner();
        var rule = new Policy(id, request.name(), request.priority(), request.enabled(),
                request.conditions(), request.action());
        if (!rule.valid()) throw new IllegalArgumentException("Invalid policy conditions or action");
        if (!policies.save(TenantContext.require(), rule)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rule;
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        TenantContext.requireOwner();
        policies.remove(TenantContext.require(), id);
    }
}
