package com.sconex.ticketmanagement.ticket.workflow;

import java.time.Instant;
import java.util.Arrays;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.notification.NotificationService;
import com.sconex.ticketmanagement.notification.NotificationType;
import com.sconex.ticketmanagement.ticket.common.Ticket;
import com.sconex.ticketmanagement.ticket.common.TicketRepository;
import com.sconex.ticketmanagement.ticket.common.TicketStatus;
import com.sconex.ticketmanagement.ticket.history.TicketHistoryService;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class TicketCloser {

    private final TicketRepository tickets;
    private final TicketHistoryService history;
    private final NotificationService notifications;

    /** One transaction per ticket so a single failure does not block the others. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean close(Long ticketId, Instant now) {
        if (tickets.closeIfDue(ticketId, now) != 1) {
            return false;
        }
        Ticket t = tickets.findById(ticketId).orElseThrow();
        history.record(t, "AUTO_CLOSED", TicketStatus.RESOLVED.name(), TicketStatus.CLOSED.name(),
                "Closed automatically 24 hours after resolution", null);
        notifications.notify(Arrays.asList(t.getCreatedBy(), t.getAssignedTo()), t.getProjectId(), t.getId(),
                NotificationType.TICKET_AUTO_CLOSED, t.getTicketNumber() + " was closed automatically");
        return true;
    }
}
