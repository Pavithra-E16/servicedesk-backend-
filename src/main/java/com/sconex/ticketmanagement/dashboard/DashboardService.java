package com.sconex.ticketmanagement.dashboard;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.dashboard.DashboardDtos.*;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.ProjectContext;
import com.sconex.ticketmanagement.ticket.common.TicketFilter;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DashboardService {

    private final DashboardRepository repository;
    private final AccessService access;
    private final com.sconex.ticketmanagement.common.TimeProvider time;
    private final com.sconex.ticketmanagement.ticket.common.TicketAccess ticketAccess;

    public Dashboard dashboard(Long projectId, TicketFilter filter) {
        ProjectContext ctx = access.require(projectId, "DASHBOARD_VIEW");
        ZoneId zone = ZoneId.of(ctx.project().getTimeZone());
        Long viewer = ticketAccess.groupViewer(ctx);
        Map<String, Long> status = repository.countBy("t.status", projectId, viewer, filter, zone);
        Map<String, Long> type = repository.countBy("t.ticket_type", projectId, viewer, filter, zone);
        long assigned = status.getOrDefault("ASSIGNED", 0L);
        long inProgress = status.getOrDefault("IN_PROGRESS", 0L);
        long open = status.getOrDefault("NEW", 0L) + assigned + inProgress;
        // Time series cover the last 90 days.
        Instant since = time.now().minus(Duration.ofDays(90));
        return new Dashboard(status.values().stream().mapToLong(Long::longValue).sum(),
                type.getOrDefault("INCIDENT", 0L), type.getOrDefault("PROBLEM", 0L),
                type.getOrDefault("ENHANCEMENT", 0L), open, assigned, inProgress,
                status.getOrDefault("RESOLVED", 0L), status.getOrDefault("CLOSED", 0L),
                repository.countUnassignedOpen(projectId, viewer, filter, zone), status, type,
                repository.countBy("i.priority", projectId, viewer, filter, zone),
                repository.developerWorkload(projectId, viewer, filter, zone),
                repository.totalHours(projectId, viewer, filter, zone),
                repository.perDay("t.created_date", projectId, viewer, filter, zone, since),
                repository.perDay("t.resolved_date", projectId, viewer, filter, zone, since));
    }

    public List<DeveloperWorkload> developerWorkload(Long projectId, TicketFilter filter) {
        ProjectContext ctx = access.require(projectId, "REPORT_VIEW");
        return repository.developerWorkload(projectId, ticketAccess.groupViewer(ctx), filter,
                ZoneId.of(ctx.project().getTimeZone()));
    }

    @PreAuthorize("@access.global('REPORT_CENTRALIZED')")
    public List<ProjectSummary> centralized() {
        return repository.projectSummaries();
    }
}
