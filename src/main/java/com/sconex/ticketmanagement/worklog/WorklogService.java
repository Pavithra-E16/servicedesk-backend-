package com.sconex.ticketmanagement.worklog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.common.Pages;
import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.ProjectContext;
import com.sconex.ticketmanagement.ticket.common.Ticket;
import com.sconex.ticketmanagement.ticket.common.TicketAccess;
import com.sconex.ticketmanagement.ticket.common.TicketRepository;
import com.sconex.ticketmanagement.ticket.common.TicketStatus;
import com.sconex.ticketmanagement.ticket.history.TicketHistoryService;
import com.sconex.ticketmanagement.user.UserDirectory;
import com.sconex.ticketmanagement.worklog.WorklogDtos.*;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class WorklogService {

    private final WorklogRepository worklogs;
    private final WorklogHistoryRepository worklogHistory;
    private final TicketRepository tickets;
    private final TicketAccess ticketAccess;
    private final AccessService access;
    private final TicketHistoryService history;
    private final UserDirectory directory;
    private final TimeProvider time;

    public WorklogResponse add(Long projectId, Long ticketId, WorklogRequest r) {
        var scoped = ticketAccess.load(projectId, ticketId);
        ProjectContext ctx = scoped.context();
        requireDeveloper(ctx);
        requireOpen(scoped.ticket());
        Worklog w = new Worklog();
        w.setTicketId(ticketId);
        w.setProjectId(projectId);
        w.setDeveloperId(ctx.userId());
        w.setCreatedDate(time.now());
        fill(w, ctx, r);
        worklogs.save(w);
        history.record(scoped.ticket(), "WORKLOG_ADDED", null, describe(w), null, ctx.userId());
        return toResponses(List.of(w)).getFirst();
    }

    public WorklogResponse update(Long projectId, Long worklogId, WorklogRequest r) {
        ProjectContext ctx = access.context(projectId);
        Worklog w = editable(ctx, worklogId);
        Ticket t = ticket(w);
        String before = describe(w);
        archive(w, "UPDATE", before, ctx);
        fill(w, ctx, r);
        w.setUpdatedDate(time.now());
        worklogs.saveAndFlush(w);
        history.record(t, "WORKLOG_UPDATED", before, describe(w), null, ctx.userId());
        return toResponses(List.of(w)).getFirst();
    }

    public void delete(Long projectId, Long worklogId) {
        ProjectContext ctx = access.context(projectId);
        Worklog w = editable(ctx, worklogId);
        String before = describe(w);
        archive(w, "DELETE", before, ctx);
        w.setDeleted(true);
        w.setUpdatedDate(time.now());
        history.record(ticket(w), "WORKLOG_DELETED", before, null, null, ctx.userId());
    }

    @Transactional(readOnly = true)
    public WorklogPage forTicket(Long projectId, Long ticketId, Pageable pageable) {
        ProjectContext ctx = ticketAccess.load(projectId, ticketId).context();
        ctx.require("WORKLOG_VIEW");
        return page(projectId, ticketId, null, null, null, null, pageable);
    }

    @Transactional(readOnly = true)
    public WorklogPage forDeveloper(Long projectId, Long developerId, LocalDate from, LocalDate to,
            Pageable pageable) {
        ProjectContext ctx = access.context(projectId);
        if (!developerId.equals(ctx.userId())) {
            ctx.require("WORKLOG_VIEW");
        }
        return page(projectId, null, developerId, from, to, ticketAccess.groupViewer(ctx), pageable);
    }

    @Transactional(readOnly = true)
    public WorklogPage forProject(Long projectId, LocalDate from, LocalDate to, Pageable pageable) {
        ProjectContext ctx = access.require(projectId, "WORKLOG_VIEW");
        return page(projectId, null, null, from, to, ticketAccess.groupViewer(ctx), pageable);
    }

    private WorklogPage page(Long projectId, Long ticketId, Long developerId, LocalDate from, LocalDate to,
            Long viewer, Pageable pageable) {
        Page<Worklog> result = worklogs.search(projectId, ticketId, developerId, from, to, viewer,
                Pages.safe(pageable, Sort.by(Sort.Direction.DESC, "workDate", "id"), "id", "workDate", "totalHours"));
        BigDecimal total = worklogs.total(projectId, ticketId, developerId, from, to, viewer);
        return new WorklogPage(total, PageResponse.of(result, this::toResponses));
    }

    public List<WorklogResponse> toResponses(List<Worklog> rows) {
        var names = directory.names(rows.stream().map(Worklog::getDeveloperId).toList());
        return rows.stream().map(w -> new WorklogResponse(w.getId(), w.getTicketId(), w.getProjectId(),
                names.ref(w.getDeveloperId()), w.getWorkDate(), w.getStartTime(), w.getEndTime(), w.getTotalHours(),
                w.getDescription(), w.getCreatedDate(), w.getUpdatedDate())).toList();
    }

    private void fill(Worklog w, ProjectContext ctx, WorklogRequest r) {
        if (r.workDate().isAfter(time.today(ctx.project().getTimeZone()))) {
            throw new ApiException(ErrorCode.INVALID_WORKLOG, "Work date cannot be in the future");
        }
        w.setWorkDate(r.workDate());
        w.setStartTime(r.startTime());
        w.setEndTime(r.endTime());
        w.setTotalHours(WorklogCalculator.hours(r.startTime(), r.endTime(),
                ctx.project().isAllowOvernightWorklogs()));
        w.setDescription(r.description());
    }

    private Worklog editable(ProjectContext ctx, Long worklogId) {
        Worklog w = worklogs.findByIdAndProjectIdAndDeletedFalse(worklogId, ctx.projectId())
                .orElseThrow(() -> ApiException.notFound("Worklog"));
        ticketAccess.requireGroupVisible(ctx, ticket(w));
        if (!ctx.has("WORKLOG_MANAGE_ALL")) {
            if (!w.getDeveloperId().equals(ctx.userId())) {
                throw new ApiException(ErrorCode.ACCESS_DENIED, "You can only change your own worklogs");
            }
            requireDeveloper(ctx);
        }
        requireOpen(ticket(w));
        return w;
    }

    private void requireDeveloper(ProjectContext ctx) {
        if (!access.isEligibleMember(ctx.projectId(), ctx.userId(), "WORKLOG_CREATE")) {
            throw new ApiException(ErrorCode.ACCESS_DENIED, "Only developers of this project can log work");
        }
    }

    private void requireOpen(Ticket t) {
        if (t.getStatus() == TicketStatus.CLOSED) {
            throw new ApiException(ErrorCode.INVALID_WORKLOG, "Worklogs of a closed ticket cannot change");
        }
    }

    private Ticket ticket(Worklog w) {
        return tickets.findByIdAndProjectIdAndDeletedFalse(w.getTicketId(), w.getProjectId())
                .orElseThrow(() -> ApiException.notFound("Ticket"));
    }

    private void archive(Worklog w, String action, String before, ProjectContext ctx) {
        worklogHistory.save(new WorklogHistory(null, w.getId(), w.getProjectId(), action, before, ctx.userId(),
                time.now()));
    }

    private static String describe(Worklog w) {
        return "worklog " + w.getId() + ": " + w.getWorkDate() + " " + w.getStartTime() + "-" + w.getEndTime() + " ("
                + w.getTotalHours() + "h) " + w.getDescription();
    }
}
