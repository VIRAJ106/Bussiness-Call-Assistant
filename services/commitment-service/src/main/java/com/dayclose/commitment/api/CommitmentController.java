package com.dayclose.commitment.api;

import com.dayclose.commitment.api.dto.ApproveCommitmentRequest;
import com.dayclose.commitment.api.dto.CreateCommitmentRequest;
import com.dayclose.commitment.api.dto.RejectCommitmentRequest;
import com.dayclose.commitment.domain.Commitment;
import com.dayclose.commitment.domain.CommitmentState;
import com.dayclose.commitment.infra.CommitmentRepository;
import com.dayclose.commitment.saga.CommitmentWorkflow;
import com.dayclose.web.TenantContext;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST API for commitments (orders/discounts/reorders) and owner approval workflow (ADR-0005).
 */
@RestController
@RequestMapping("/v1/commitments")
public class CommitmentController {

    private final CommitmentRepository commitmentRepository;
    private final CommitmentWorkflow workflow;

    public CommitmentController(CommitmentRepository commitmentRepository, CommitmentWorkflow workflow) {
        this.commitmentRepository = commitmentRepository;
        this.workflow = workflow;
    }

    @PostMapping
    public ResponseEntity<Commitment> createCommitment(@Valid @RequestBody CreateCommitmentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(workflow.create(request));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Commitment> getCommitment(@PathVariable UUID id) {
        UUID tenantId = TenantContext.require();

        return commitmentRepository.findById(tenantId, id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping
    public ResponseEntity<List<Commitment>> listCommitments(
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String customerRef,
            @RequestParam(defaultValue = "50") int limit) {
        UUID tenantId = TenantContext.require();

        limit = Math.clamp(limit, 1, 100);

        List<Commitment> commitments;
        if (state != null) {
            commitments = commitmentRepository.listByState(tenantId, CommitmentState.fromString(state), limit);
        } else if (customerRef != null) {
            commitments = commitmentRepository.listByCustomer(tenantId, customerRef, limit);
        } else {
            commitments = commitmentRepository.listByState(tenantId, CommitmentState.PENDING_APPROVAL, limit);
        }

        return ResponseEntity.ok(commitments);
    }

    @PostMapping("/{id}/approve")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void approveCommitment(@PathVariable UUID id, @Valid @RequestBody ApproveCommitmentRequest request) {
        workflow.review(id, true, request.reason());
    }

    @PostMapping("/{id}/reject")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void rejectCommitment(@PathVariable UUID id, @Valid @RequestBody RejectCommitmentRequest request) {
        workflow.review(id, false, request.reason());
    }
}
