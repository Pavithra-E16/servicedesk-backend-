package com.sconex.ticketmanagement.ticket.assignment;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.notification.NotificationService;
import com.sconex.ticketmanagement.notification.NotificationType;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.ProjectContext;
import com.sconex.ticketmanagement.ticket.common.*;
import com.sconex.ticketmanagement.ticket.common.TicketDtos.*;
import com.sconex.ticketmanagement.ticket.history.TicketHistoryService;
import com.sconex.ticketmanagement.user.UserDirectory;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class AssignmentService {

    private final AssignmentHistoryRepository repository;
    private final TicketRepository tickets;
    private final TicketAccess ticketAccess;
    private final TicketService ticketService;
    private final AccessService access;
    private final TicketHistoryService history;
    private final NotificationService notifications;
    private final UserDirectory directory;
    private final TimeProvider time;

    public TicketResponse assign(Long projectId, Long ticketId, AssignRequest request, boolean reassign) {
        var scoped = ticketAccess.load(projectId, ticketId);
        ProjectContext ctx = scoped.context();
        Ticket t = scoped.ticket();
        Long target = request.assigneeId() != null ? request.assigneeId() : ctx.userId();

        ctx.require(target.equals(ctx.userId()) && !reassign ? "TICKET_ASSIGN_SELF" : "TICKET_ASSIGN_OTHERS");
        if (t.getStatus() == TicketStatus.RESOLVED || t.getStatus() == TicketStatus.CLOSED) {
            throw new ApiException(ErrorCode.INVALID_TRANSITION, "A " + t.getStatus() + " ticket cannot be assigned");
        }
        Long previous = t.getAssignedTo();
        if (!reassign && previous != null) {
            throw new ApiException(ErrorCode.INVALID_TRANSITION, "Ticket is already assigned; use reassign");
        }
        if (reassign && (previous == null || previous.equals(target))) {
            throw new ApiException(ErrorCode.INVALID_TRANSITION,
                    previous == null ? "Ticket is unassigned; use assign" : "Ticket already has this assignee");
        }
        if (!access.isEligibleMember(projectId, target, "TICKET_BE_ASSIGNED")) {
            throw new ApiException(ErrorCode.INVALID_MEMBERSHIP,
                    "Assignee must be an active developer in this project");
        }

        TicketStatus before = t.getStatus();
        t.setAssignedTo(target);
        if (before == TicketStatus.NEW) {
            t.setStatus(TicketStatus.ASSIGNED);
        }
        t.setUpdatedBy(ctx.userId());
        t.setUpdatedDate(time.now());
        // Optimistic locking turns two simultaneous assignments into one success and one conflict.
        tickets.saveAndFlush(t);

        AssignmentHistory row = new AssignmentHistory();
        row.setTicketId(ticketId);
        row.setProjectId(projectId);
        row.setPreviousAssignee(previous);
        row.setNewAssignee(target);
        row.setAssignedBy(ctx.userId());
        row.setAssignedDate(time.now());
        row.setComments(request.comments());
        repository.save(row);

        history.record(t, reassign ? "REASSIGNED" : "ASSIGNED", previous == null ? null : String.valueOf(previous),
                String.valueOf(target), request.comments(), ctx.userId());
        if (before != t.getStatus()) {
            history.record(t, "STATUS_CHANGED", before.name(), t.getStatus().name(), null, ctx.userId());
        }
        notifications.notify(Arrays.asList(target, previous, t.getCreatedBy()), projectId, ticketId,
                reassign ? NotificationType.TICKET_REASSIGNED : NotificationType.TICKET_ASSIGNED,
                t.getTicketNumber() + (reassign ? " was reassigned" : " was assigned"));
        return ticketService.response(t);
    }

    @Transactional(readOnly = true)
    public List<AssignmentView> list(Long projectId, Long ticketId) {
        ticketAccess.load(projectId, ticketId);
        var rows = repository.findByProjectIdAndTicketIdOrderById(projectId, ticketId);
        var names = directory.names(rows.stream()
                .flatMap(r -> Stream.of(r.getPreviousAssignee(), r.getNewAssignee(), r.getAssignedBy()))
                .filter(Objects::nonNull).toList());
        return rows.stream().map(r -> new AssignmentView(r.getId(), names.ref(r.getPreviousAssignee()),
                names.ref(r.getNewAssignee()), names.ref(r.getAssignedBy()), r.getAssignedDate(), r.getComments()))
                .toList();
    }
}
