package com.sconex.ticketmanagement.dashboard;

import org.springframework.web.bind.annotation.*;

import com.sconex.ticketmanagement.dashboard.DashboardDtos.Dashboard;
import com.sconex.ticketmanagement.ticket.common.TicketFilter;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService service;

    @GetMapping("/api/projects/{projectId}/dashboard")
    @Operation(summary = "Project metrics (DASHBOARD_VIEW)")
    public Dashboard dashboard(@PathVariable Long projectId, TicketFilter filter) {
        return service.dashboard(projectId, filter);
    }
}
