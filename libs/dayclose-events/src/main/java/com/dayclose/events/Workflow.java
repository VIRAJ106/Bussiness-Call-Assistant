package com.dayclose.events;

import java.util.List;
import java.util.UUID;

/** correlation_id is the commitment ID throughout the workflow. */
public final class Workflow {
    private Workflow() {}

    public record Line(UUID reservationId, UUID itemId, UUID locationId, int qty, int pricePaise) {}
    public record Decision(String customerRef, List<Line> lines) {}
    public record Resolution(boolean committed, String reason) {}
    public record Notice(String customerRef, int itemCount, int totalPaise, String reason) {}
}
