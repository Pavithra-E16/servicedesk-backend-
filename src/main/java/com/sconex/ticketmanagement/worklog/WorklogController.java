package com.sconex.ticketmanagement.worklog;

import java.time.LocalDate;

import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import com.sconex.ticketmanagement.worklog.WorklogDtos.*;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/projects/{projectId}")
@RequiredArgsConstructor
public class WorklogController {

    private final WorklogService service;

    @PostMapping("/tickets/{ticketId}/worklogs")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Log work (project developer with WORKLOG_CREATE)")
    public WorklogResponse add(@PathVariable Long projectId, @PathVariable Long ticketId,
            @Valid @RequestBody WorklogRequest request) {
        return service.add(projectId, ticketId, request);
    }

    @GetMapping("/tickets/{ticketId}/worklogs")
    public WorklogPage forTicket(@PathVariable Long projectId, @PathVariable Long ticketId, Pageable pageable) {
        return service.forTicket(projectId, ticketId, pageable);
    }

    @PutMapping("/worklogs/{worklogId}")
    @Operation(summary = "Edit own worklog (or WORKLOG_MANAGE_ALL)")
    public WorklogResponse update(@PathVariable Long projectId, @PathVariable Long worklogId,
            @Valid @RequestBody WorklogRequest request) {
        return service.update(projectId, worklogId, request);
    }

    @DeleteMapping("/worklogs/{worklogId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long projectId, @PathVariable Long worklogId) {
        service.delete(projectId, worklogId);
    }

    @GetMapping("/developers/{developerId}/worklogs")
    public WorklogPage forDeveloper(@PathVariable Long projectId, @PathVariable Long developerId,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to, Pageable pageable) {
        return service.forDeveloper(projectId, developerId, from, to, pageable);
    }

    @GetMapping("/worklogs")
    public WorklogPage forProject(@PathVariable Long projectId,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to, Pageable pageable) {
        return service.forProject(projectId, from, to, pageable);
    }
}
