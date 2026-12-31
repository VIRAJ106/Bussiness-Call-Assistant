package com.dayclose.commitment.saga;

import com.dayclose.commitment.api.dto.CreateCommitmentRequest;
import com.dayclose.commitment.domain.*;
import com.dayclose.commitment.infra.*;
import com.dayclose.events.*;
import com.dayclose.web.TenantContext;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import static com.dayclose.commitment.domain.CommitmentState.*;
import static com.dayclose.events.EventTypes.*;

@Service
public class CommitmentWorkflow {
    private final CommitmentRepository orders;
    private final CommitmentLineRepository lines;
    private final PolicyRepository policies;
    private final Outbox outbox;
    private final Inbox inbox;
    private final ReservationLookup reservations;

    public CommitmentWorkflow(CommitmentRepository orders, CommitmentLineRepository lines,
                              PolicyRepository policies, Outbox outbox, Inbox inbox, ReservationLookup reservations) {
        this.orders = orders;
        this.lines = lines;
        this.policies = policies;
        this.outbox = outbox;
        this.inbox = inbox;
        this.reservations = reservations;
    }

    @Transactional
    public Commitment create(CreateCommitmentRequest request) {
        UUID tenant = TenantContext.require();
        var type = CommitmentType.fromString(request.type());
        int total = 0;
        int quantity = 0;
        var ids = new HashSet<UUID>();
        for (var line : request.lines()) {
            if (type == CommitmentType.ORDER && (line.reservationId() == null || !ids.add(line.reservationId()))) {
                throw new IllegalArgumentException("Each order line needs a distinct reservation");
            }
            if (type != CommitmentType.ORDER && line.reservationId() != null) {
                throw new IllegalArgumentException("Only orders can consume reservations");
            }
            try {
                total = Math.addExact(total, Math.multiplyExact(line.qty(), line.pricePaise()));
                quantity = Math.addExact(quantity, line.qty());
            } catch (ArithmeticException overflow) {
                throw new IllegalArgumentException("Quantity or total exceeds supported range");
            }
        }
        UUID id = request.commitmentId();
        if (id == null) {
            id = type == CommitmentType.ORDER
                    ? reservations.lookup(tenant, request.lines().getFirst().reservationId()) : UUID.randomUUID();
        }
        orders.lockCreation(id);
        var prior = orders.findById(tenant, id);
        if (prior.isPresent()) {
            var expected = request.lines().stream().map(l -> new Workflow.Line(l.reservationId(), l.itemId(),
                    l.locationId(), l.qty(), l.pricePaise())).toList();
            if (prior.get().type() != type || !Objects.equals(prior.get().customerRef(), request.customerRef())
                    || !details(id).equals(expected)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Commitment ID already used");
            }
            return prior.get();
        }
        if (type == CommitmentType.ORDER) reservations.verify(tenant, id, request);
        var match = Policy.match(policies.list(tenant), type, total, quantity);
        boolean auto = match != null && Policy.AUTO.equals(match.action());
        var order = orders.create(id, tenant, request.customerRef(), type, auto ? 1 : 2, total, "INR", request.metadata());
        for (var line : request.lines()) {
            lines.create(id, line.itemId(), line.locationId(), line.reservationId(), line.qty(), line.pricePaise());
        }
        orders.transition(id, PENDING_APPROVAL, "agent", match == null ? "Owner review by default" : "Policy " + match.id());
        if (auto) decide(order, true, "policy:" + match.id(), match.name());
        return orders.findById(tenant, id).orElseThrow();
    }

    private List<Workflow.Line> details(UUID id) {
        return lines.findByCommitment(id).stream().map(l -> new Workflow.Line(l.reservationId(), l.itemId(),
                l.locationId(), l.qty(), l.pricePaise())).toList();
    }

    @Transactional
    public void review(UUID id, boolean approve, String reason) {
        String owner = TenantContext.requireOwner();
        var order = orders.lock(TenantContext.require(), id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown commitment"));
        if (approve && Set.of(APPROVED, COMMITTED, FAILED).contains(order.state())) return;
        if (!approve && order.state() == REJECTED) return;
        if (!order.isPendingApproval()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Already reviewed");
        decide(order, approve, owner, reason);
    }

    private void decide(Commitment order, boolean approve, String actor, String reason) {
        orders.transition(order.id(), approve ? APPROVED : REJECTED, actor, reason);
        if (order.type() != CommitmentType.ORDER) {
            if (approve) orders.transition(order.id(), COMMITTED, actor, "Approved without a stock movement");
            return;
        }
        var reserved = details(order.id());
        outbox.append(approve ? COMMITMENT_APPROVED : COMMITMENT_REJECTED, order.tenantId(), order.id(), null,
                new Workflow.Decision(order.customerRef(), reserved));
    }

    @RabbitListener(queues = RabbitTopology.RESULTS)
    @Transactional
    public void resolved(Message message) {
        inbox.consume(message, Set.of(STOCK_RESOLVED), event -> {
            var result = EventSerializer.deserializePayload(event, Workflow.Resolution.class);
            var order = orders.lock(event.tenantId(), event.correlationId()).orElseThrow();
            String outcome;
            if (order.state() == APPROVED) {
                orders.transition(order.id(), result.committed() ? COMMITTED : FAILED, "inventory", result.reason());
                outcome = result.committed() ? COMMITMENT_COMMITTED : COMMITMENT_FAILED;
            } else if (order.state() == REJECTED && !result.committed()) {
                outcome = COMMITMENT_DECLINED;
            } else {
                return;
            }
            int count = details(order.id()).stream().mapToInt(Workflow.Line::qty).sum();
            outbox.append(outcome, event.tenantId(), order.id(), event.eventId(),
                    new Workflow.Notice(order.customerRef(), count, order.totalPaise(), result.reason()));
        });
    }
}
