package com.sconex.ticketmanagement.report;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.sconex.ticketmanagement.dashboard.DashboardDtos.DeveloperWorkload;
import com.sconex.ticketmanagement.dashboard.DashboardDtos.ProjectSummary;
import com.sconex.ticketmanagement.dashboard.DashboardService;
import com.sconex.ticketmanagement.ticket.common.TicketFilter;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class ReportController {

    private static final MediaType XLSX = MediaType
            .parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ReportService reports;
    private final DashboardService dashboards;
    private final TableExporter exporter;

    @GetMapping("/api/projects/{projectId}/reports/tickets")
    @Operation(summary = "Ticket report (REPORT_VIEW; format=csv|xlsx also needs REPORT_EXPORT)")
    public ResponseEntity<?> tickets(@PathVariable Long projectId, TicketFilter filter,
            @RequestParam(defaultValue = "json") ExportFormat format, Pageable pageable) {
        return format == ExportFormat.json ? ResponseEntity.ok(reports.tickets(projectId, filter, pageable))
                : file(reports.ticketTable(projectId, filter), format);
    }

    @GetMapping("/api/projects/{projectId}/reports/worklogs")
    public ResponseEntity<?> worklogs(@PathVariable Long projectId,
            @RequestParam(required = false) Long developerId,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "json") ExportFormat format, Pageable pageable) {
        return format == ExportFormat.json
                ? ResponseEntity.ok(reports.worklogs(projectId, developerId, from, to, pageable))
                : file(reports.worklogTable(projectId, developerId, from, to), format);
    }

    @GetMapping("/api/projects/{projectId}/reports/developer-workload")
    public ResponseEntity<?> workload(@PathVariable Long projectId, TicketFilter filter,
            @RequestParam(defaultValue = "json") ExportFormat format) {
        if (format != ExportFormat.json) {
            reports.requireExport(projectId);
        }
        List<DeveloperWorkload> data = dashboards.developerWorkload(projectId, filter);
        if (format == ExportFormat.json) {
            return ResponseEntity.ok(data);
        }
        return file(new Table("Developer workload",
                List.of("Developer", "Open", "Resolved", "Closed", "Logged Hours"),
                data.stream().map(d -> Arrays.<Object>asList(d.developerName(), d.openTickets(), d.resolvedTickets(),
                        d.closedTickets(), d.loggedHours())).toList()), format);
    }

    @GetMapping("/api/reports/centralized")
    @Operation(summary = "Cross-project summary (global REPORT_CENTRALIZED)")
    public ResponseEntity<?> centralized(@RequestParam(defaultValue = "json") ExportFormat format) {
        List<ProjectSummary> data = dashboards.centralized();
        if (format == ExportFormat.json) {
            return ResponseEntity.ok(data);
        }
        return file(new Table("Projects",
                List.of("Code", "Name", "Status", "Total", "Open", "Resolved", "Closed", "Hours"),
                data.stream().map(p -> Arrays.<Object>asList(p.projectCode(), p.projectName(), p.status(), p.total(),
                        p.open(), p.resolved(), p.closed(), p.totalWorklogHours())).toList()), format);
    }

    private ResponseEntity<byte[]> file(Table table, ExportFormat format) {
        boolean csv = format == ExportFormat.csv;
        String fileName = table.name().toLowerCase().replace(' ', '-') + "." + format.name();
        return ResponseEntity.ok()
                .contentType(csv ? new MediaType("text", "csv") : XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(fileName).build().toString())
                .body(csv ? exporter.csv(table) : exporter.xlsx(table));
    }
}
