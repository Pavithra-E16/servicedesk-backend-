package com.sconex.ticketmanagement.ticket.common;

import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.ticket.assignment.AssignmentService;
import com.sconex.ticketmanagement.ticket.common.TicketDtos.*;
import com.sconex.ticketmanagement.ticket.history.TicketHistoryService;
import com.sconex.ticketmanagement.ticket.workflow.WorkflowService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/projects/{projectId}")
@RequiredArgsConstructor
public class TicketController {

    private final TicketService service;
    private final AssignmentService assignmentService;
    private final WorkflowService workflow;
    private final TicketHistoryService history;
    private final TicketAccess ticketAccess;
    private final com.sconex.ticketmanagement.appgroup.TicketCustomerLinks customerLinks;
    private final com.sconex.ticketmanagement.appgroup.TicketFormOptionsService formOptions;

    @PostMapping("/incidents")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create incident (TICKET_CREATE_INCIDENT)")
    public TicketResponse createIncident(@PathVariable Long projectId,
            @Valid @RequestBody CreateIncidentRequest request) {
        return service.createIncident(projectId, request);
    }

    @PostMapping("/problems")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create problem (TICKET_CREATE_PROBLEM)")
    public TicketResponse createProblem(@PathVariable Long projectId,
            @Valid @RequestBody CreateProblemRequest request) {
        return service.createProblem(projectId, request);
    }

    @PostMapping("/enhancements")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create enhancement (TICKET_CREATE_ENHANCEMENT)")
    public TicketResponse createEnhancement(@PathVariable Long projectId,
            @Valid @RequestBody CreateEnhancementRequest request) {
        return service.createEnhancement(projectId, request);
    }

    @GetMapping("/incidents")
    public PageResponse<TicketSummary> incidents(@PathVariable Long projectId, TicketFilter filter,
            Pageable pageable) {
        return service.search(projectId, filter.withType(TicketType.INCIDENT), pageable);
    }

    @GetMapping("/problems")
    public PageResponse<TicketSummary> problems(@PathVariable Long projectId, TicketFilter filter,
            Pageable pageable) {
        return service.search(projectId, filter.withType(TicketType.PROBLEM), pageable);
    }

    @GetMapping("/enhancements")
    public PageResponse<TicketSummary> enhancements(@PathVariable Long projectId, TicketFilter filter,
            Pageable pageable) {
        return service.search(projectId, filter.withType(TicketType.ENHANCEMENT), pageable);
    }

    @GetMapping("/tickets")
    @Operation(summary = "Search tickets (TICKET_VIEW_ALL; TICKET_VIEW_GROUP: support groups, assigned and own; "
            + "TICKET_VIEW_OWN: own)")
    public PageResponse<TicketSummary> tickets(@PathVariable Long projectId, TicketFilter filter, Pageable pageable) {
        return service.search(projectId, filter, pageable);
    }

    @GetMapping("/ticket-form/application-options")
    @Operation(summary = "Application groups and applications selectable on the ticket form "
            + "(any ticket create/update permission; no CUSTOMER_VIEW or APPLICATION_VIEW needed)",
            description = "Active groups of active customers with their active applications. Business users get "
                    + "the groups of their own customers, TICKET_VIEW_GROUP staff their support groups, "
                    + "TICKET_VIEW_ALL everything. customerUserId is the caller's own association with the "
                    + "customer, null when the caller is not a customer user.")
    public List<com.sconex.ticketmanagement.appgroup.TicketFormOptionsService.GroupOption> applicationOptions(
            @PathVariable Long projectId) {
        return formOptions.applicationOptions(projectId);
    }

    @GetMapping("/tickets/{ticketId}")
    public TicketResponse get(@PathVariable Long projectId, @PathVariable Long ticketId) {
        return service.get(projectId, ticketId);
    }

    @PutMapping("/tickets/{ticketId}")
    @Operation(summary = "Update ticket (TICKET_UPDATE, or the creator while NEW)")
    public TicketResponse update(@PathVariable Long projectId, @PathVariable Long ticketId,
            @Valid @RequestBody UpdateTicketRequest request) {
        return service.update(projectId, ticketId, request);
    }

    @DeleteMapping("/tickets/{ticketId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Soft-delete ticket (TICKET_DELETE); 409 while worklogs or linked problems exist")
    public void delete(@PathVariable Long projectId, @PathVariable Long ticketId) {
        service.delete(projectId, ticketId);
    }

    @GetMapping("/tickets/{ticketId}/history")
    public List<HistoryView> history(@PathVariable Long projectId, @PathVariable Long ticketId) {
        return history.list(projectId, ticketId);
    }

    @GetMapping("/tickets/{ticketId}/support-team")
    @Operation(summary = "Support team of the ticket's application group, for assignment (APPLICATION_GROUP_SUPPORT_VIEW)",
            description = "Empty when the ticket has no application group. Assignment rules are unchanged: "
                    + "any active developer of the project can still be assigned.")
    public List<com.sconex.ticketmanagement.appgroup.AppGroupDtos.SupportMemberResponse> supportTeam(
            @PathVariable Long projectId, @PathVariable Long ticketId) {
        var scoped = ticketAccess.load(projectId, ticketId);
        return customerLinks.supportTeam(scoped.context(), scoped.ticket());
    }

    @GetMapping("/tickets/{ticketId}/assignments")
    public List<AssignmentView> assignments(@PathVariable Long projectId, @PathVariable Long ticketId) {
        return assignmentService.list(projectId, ticketId);
    }

    @PostMapping("/tickets/{ticketId}/assign")
    @Operation(summary = "Assign an unassigned ticket (TICKET_ASSIGN_SELF / TICKET_ASSIGN_OTHERS)")
    public TicketResponse assign(@PathVariable Long projectId, @PathVariable Long ticketId,
            @Valid @RequestBody AssignRequest request) {
        return assignmentService.assign(projectId, ticketId, request, false);
    }

    @PostMapping("/tickets/{ticketId}/reassign")
    public TicketResponse reassign(@PathVariable Long projectId, @PathVariable Long ticketId,
            @Valid @RequestBody AssignRequest request) {
        return assignmentService.assign(projectId, ticketId, request, true);
    }

    @PatchMapping("/tickets/{ticketId}/status")
    @Operation(summary = "Move ASSIGNED to IN_PROGRESS (TICKET_STATUS_UPDATE) or resolve")
    public TicketResponse status(@PathVariable Long projectId, @PathVariable Long ticketId,
            @Valid @RequestBody StatusChangeRequest request) {
        return workflow.changeStatus(projectId, ticketId, request);
    }

    @PostMapping("/tickets/{ticketId}/resolve")
    @Operation(summary = "Resolve (TICKET_RESOLVE). Auto-closes 24 hours later.")
    public TicketResponse resolve(@PathVariable Long projectId, @PathVariable Long ticketId,
            @Valid @RequestBody ResolveRequest request) {
        return workflow.resolve(projectId, ticketId, request.comments());
    }

    @PostMapping("/tickets/{ticketId}/reopen")
    @Operation(summary = "Reopen before the deadline (TICKET_REOPEN, or TICKET_REOPEN_OWN for your tickets)")
    public TicketResponse reopen(@PathVariable Long projectId, @PathVariable Long ticketId,
            @Valid @RequestBody ReopenRequest request) {
        return workflow.reopen(projectId, ticketId, request.reason());
    }
}
