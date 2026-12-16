package com.sconex.ticketmanagement.report;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.common.Pages;
import com.sconex.ticketmanagement.config.AppProperties;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.ProjectContext;
import com.sconex.ticketmanagement.ticket.common.TicketDtos.TicketSummary;
import com.sconex.ticketmanagement.ticket.common.TicketFilter;
import com.sconex.ticketmanagement.ticket.common.TicketService;
import com.sconex.ticketmanagement.user.UserDirectory.UserRef;
import com.sconex.ticketmanagement.worklog.Worklog;
import com.sconex.ticketmanagement.worklog.WorklogDtos.WorklogResponse;
import com.sconex.ticketmanagement.worklog.WorklogRepository;
import com.sconex.ticketmanagement.worklog.WorklogService;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReportService {

    private final AccessService access;
    private final TicketService tickets;
    private final com.sconex.ticketmanagement.ticket.common.TicketAccess ticketAccess;
    private final WorklogRepository worklogs;
    private final WorklogService worklogService;
    private final AppProperties properties;

    public PageResponse<TicketSummary> tickets(Long projectId, TicketFilter filter, Pageable pageable) {
        ProjectContext ctx = access.require(projectId, "REPORT_VIEW");
        var page = tickets.find(ctx, filter,
                Pages.safe(pageable, Sort.by("id"), "id", "createdDate", "status", "ticketType"));
        return PageResponse.of(page, tickets::summaries);
    }

    public Table ticketTable(Long projectId, TicketFilter filter) {
        ProjectContext ctx = requireExport(projectId);
        var page = tickets.find(ctx, filter, exportPage(Sort.by("id")));
        checkSize(page.getTotalElements());
        ZoneId zone = ZoneId.of(ctx.project().getTimeZone());
        List<List<Object>> rows = tickets.summaries(page.getContent()).stream()
                .map(t -> Arrays.<Object>asList(t.ticketNumber(), t.type().name(), t.summary(), t.status().name(),
                        t.priority() == null ? null : t.priority().name(), name(t.assignedTo()), name(t.createdBy()),
                        local(t.createdDate(), zone), local(t.resolvedDate(), zone)))
                .toList();
        return new Table("Tickets", List.of("Ticket Number", "Type", "Summary", "Status", "Priority", "Assigned To",
                "Created By", "Created", "Resolved"), rows);
    }

    public PageResponse<WorklogResponse> worklogs(Long projectId, Long developerId, LocalDate from, LocalDate to,
            Pageable pageable) {
        ProjectContext ctx = access.require(projectId, "REPORT_VIEW");
        var page = worklogs.search(projectId, null, developerId, from, to, ticketAccess.groupViewer(ctx),
                Pages.safe(pageable, Sort.by("workDate", "id"), "id", "workDate", "totalHours"));
        return PageResponse.of(page, worklogService::toResponses);
    }

    public Table worklogTable(Long projectId, Long developerId, LocalDate from, LocalDate to) {
        ProjectContext ctx = requireExport(projectId);
        var page = worklogs.search(projectId, null, developerId, from, to, ticketAccess.groupViewer(ctx),
                exportPage(Sort.by("workDate", "id")));
        checkSize(page.getTotalElements());
        List<Worklog> content = page.getContent();
        List<List<Object>> rows = worklogService.toResponses(content).stream()
                .map(w -> Arrays.<Object>asList(w.ticketId(), name(w.developer()), w.workDate(), w.startTime(),
                        w.endTime(), w.totalHours(), w.description()))
                .toList();
        return new Table("Worklogs",
                List.of("Ticket Id", "Developer", "Work Date", "Start", "End", "Hours", "Description"), rows);
    }

    public ProjectContext requireExport(Long projectId) {
        ProjectContext ctx = access.require(projectId, "REPORT_VIEW");
        ctx.require("REPORT_EXPORT");
        return ctx;
    }

    private Pageable exportPage(Sort sort) {
        return PageRequest.of(0, properties.report().maxExportRows(), sort);
    }

    private void checkSize(long total) {
        // Never silently truncate an export.
        if (total > properties.report().maxExportRows()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Export has " + total + " rows, above the limit of "
                    + properties.report().maxExportRows() + ". Narrow the filters.");
        }
    }

    private static String name(UserRef ref) {
        return ref == null ? null : ref.name();
    }

    private static String local(Instant instant, ZoneId zone) {
        return instant == null ? null
                : instant.atZone(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }
}
