package com.sconex.ticketmanagement.ticket.workflow;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;

import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.ticket.common.TicketStatus;

/** The state machine. RESOLVED to IN_PROGRESS is reopening; RESOLVED to CLOSED is automatic. */
public final class TicketWorkflow {

    public static final Duration AUTO_CLOSE_AFTER = Duration.ofHours(24);

    private static final Map<TicketStatus, Set<TicketStatus>> ALLOWED = Map.of(
            TicketStatus.NEW, Set.of(TicketStatus.ASSIGNED),
            TicketStatus.ASSIGNED, Set.of(TicketStatus.IN_PROGRESS),
            TicketStatus.IN_PROGRESS, Set.of(TicketStatus.RESOLVED),
            TicketStatus.RESOLVED, Set.of(TicketStatus.CLOSED, TicketStatus.IN_PROGRESS),
            TicketStatus.CLOSED, Set.of());

    private TicketWorkflow() {
    }

    public static void requireTransition(TicketStatus from, TicketStatus to) {
        if (!ALLOWED.get(from).contains(to)) {
            throw new ApiException(ErrorCode.INVALID_TRANSITION, "Cannot move a ticket from " + from + " to " + to);
        }
    }

    /** Strictly before the deadline. */
    public static boolean canReopen(TicketStatus status, Instant autoCloseDate, Instant now) {
        return status == TicketStatus.RESOLVED && autoCloseDate != null && now.isBefore(autoCloseDate);
    }
}
