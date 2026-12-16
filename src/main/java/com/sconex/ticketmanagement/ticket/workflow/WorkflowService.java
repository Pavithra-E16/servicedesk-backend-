package com.sconex.ticketmanagement.ticket.workflow;

import java.time.Instant;
import java.util.Arrays;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.notification.NotificationService;
import com.sconex.ticketmanagement.notification.NotificationType;
import com.sconex.ticketmanagement.security.ProjectContext;
import com.sconex.ticketmanagement.ticket.common.*;
import com.sconex.ticketmanagement.ticket.common.TicketDtos.StatusChangeRequest;
import com.sconex.ticketmanagement.ticket.common.TicketDtos.TicketResponse;
import com.sconex.ticketmanagement.ticket.history.TicketHistoryService;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class WorkflowService {

    private final TicketRepository tickets;
    private final TicketAccess ticketAccess;
    private final TicketService ticketService;
    private final TicketHistoryService history;
    private final NotificationService notifications;
    private final TimeProvider time;

    public TicketResponse changeStatus(Long projectId, Long ticketId, StatusChangeRequest request) {
        if (request.status() == TicketStatus.RESOLVED) {
            return resolve(projectId, ticketId, request.comments());
        }
        var scoped = ticketAccess.load(projectId, ticketId);
        ProjectContext ctx = scoped.context();
        Ticket t = scoped.ticket();
        ctx.require("TICKET_STATUS_UPDATE");
        // ASSIGNED happens through assignment, CLOSED through the scheduler, reopening through /reopen.
        if (request.status() != TicketStatus.IN_PROGRESS || t.getStatus() == TicketStatus.RESOLVED) {
            throw new ApiException(ErrorCode.INVALID_TRANSITION,
                    "Cannot set status " + request.status() + " directly from " + t.getStatus());
        }
        TicketWorkflow.requireTransition(t.getStatus(), request.status());
        move(t, ctx, request.status(), request.comments(), time.now());
        notify(t, NotificationType.TICKET_STATUS_CHANGED, " is now " + t.getStatus());
        return ticketService.response(t);
    }

    public TicketResponse resolve(Long projectId, Long ticketId, String comments) {
        var scoped = ticketAccess.load(projectId, ticketId);
        ProjectContext ctx = scoped.context();
        Ticket t = scoped.ticket();
        ctx.require("TICKET_RESOLVE");
        TicketWorkflow.requireTransition(t.getStatus(), TicketStatus.RESOLVED);
        Instant now = time.now();
        t.setResolvedBy(ctx.userId());
        t.setResolvedDate(now);
        t.setAutoCloseDate(now.plus(TicketWorkflow.AUTO_CLOSE_AFTER));
        move(t, ctx, TicketStatus.RESOLVED, comments, now);
        history.record(t, "RESOLVED", null, "autoCloseDate=" + t.getAutoCloseDate(), comments, ctx.userId());
        notify(t, NotificationType.TICKET_RESOLVED, " was resolved");
        return ticketService.response(t);
    }

    public TicketResponse reopen(Long projectId, Long ticketId, String reason) {
        var scoped = ticketAccess.load(projectId, ticketId);
        ProjectContext ctx = scoped.context();
        Ticket t = scoped.ticket();
        boolean ownAllowed = ctx.has("TICKET_REOPEN_OWN") && t.getCreatedBy().equals(ctx.userId());
        if (!ownAllowed) {
            ctx.require("TICKET_REOPEN");
        }
        Instant now = time.now();
        if (t.getStatus() != TicketStatus.RESOLVED) {
            throw new ApiException(ErrorCode.INVALID_TRANSITION, "Only a RESOLVED ticket can be reopened");
        }
        if (!TicketWorkflow.canReopen(t.getStatus(), t.getAutoCloseDate(), now)
                || tickets.reopenIfOpenWindow(ticketId, projectId, ctx.userId(), reason, now) != 1) {
            throw new ApiException(ErrorCode.REOPEN_WINDOW_EXPIRED,
                    "The reopen window has closed or the ticket changed");
        }
        Ticket reopened = tickets.findById(ticketId).orElseThrow();
        history.record(reopened, "REOPENED", TicketStatus.RESOLVED.name(), TicketStatus.IN_PROGRESS.name(), reason,
                ctx.userId());
        notify(reopened, NotificationType.TICKET_REOPENED, " was reopened");
        return ticketService.response(reopened);
    }

    private void move(Ticket t, ProjectContext ctx, TicketStatus to, String comments, Instant now) {
        TicketStatus from = t.getStatus();
        t.setStatus(to);
        t.setUpdatedBy(ctx.userId());
        t.setUpdatedDate(now);
        tickets.saveAndFlush(t);
        history.record(t, "STATUS_CHANGED", from.name(), to.name(), comments, ctx.userId());
    }

    private void notify(Ticket t, NotificationType type, String suffix) {
        notifications.notify(Arrays.asList(t.getCreatedBy(), t.getAssignedTo()), t.getProjectId(), t.getId(), type,
                t.getTicketNumber() + suffix);
    }
}
