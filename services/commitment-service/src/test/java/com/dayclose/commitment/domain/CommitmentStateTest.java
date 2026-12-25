package com.dayclose.commitment.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CommitmentStateTest {
    private static Commitment commitment(CommitmentState state) {
        return new Commitment(UUID.randomUUID(), UUID.randomUUID(), "test-customer",
                CommitmentType.ORDER, 1, state, 500, "INR", "{}",
                Instant.EPOCH, Instant.EPOCH);
    }

    @Test
    void onlyAllowsDocumentedStateTransitions() {
        Map<CommitmentState, Set<CommitmentState>> allowed = Map.of(
                CommitmentState.CREATED, Set.of(CommitmentState.PENDING_APPROVAL),
                CommitmentState.PENDING_APPROVAL, Set.of(CommitmentState.APPROVED, CommitmentState.REJECTED),
                CommitmentState.APPROVED, Set.of(CommitmentState.COMMITTED, CommitmentState.FAILED)
        );
        Set<CommitmentState> terminal = Set.of(
                CommitmentState.REJECTED, CommitmentState.COMMITTED, CommitmentState.FAILED);

        for (CommitmentState from : CommitmentState.values()) {
            Commitment current = commitment(from);
            assertEquals(terminal.contains(from), current.isTerminal(), from.name());
            assertEquals(from == CommitmentState.PENDING_APPROVAL, current.isPendingApproval(), from.name());
            for (CommitmentState to : CommitmentState.values()) {
                assertEquals(allowed.getOrDefault(from, Set.of()).contains(to),
                        current.canTransitionTo(to), from + " -> " + to);
            }
        }
    }

    @Test
    @ResourceLock(Resources.LOCALE)
    void databaseEnumValuesDoNotDependOnDefaultLocale() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertEquals("pending_approval", CommitmentState.PENDING_APPROVAL.toDbValue());
            assertEquals(CommitmentState.PENDING_APPROVAL, CommitmentState.fromString("pending_approval"));
            assertEquals("discount", CommitmentType.DISCOUNT.toDbValue());
            assertEquals(CommitmentType.DISCOUNT, CommitmentType.fromString("discount"));
        } finally {
            Locale.setDefault(original);
        }
    }
}
