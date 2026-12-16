package com.sconex.ticketmanagement.ticket.common;

import java.time.Instant;
import java.time.LocalDate;

import com.sconex.ticketmanagement.user.UserDirectory.UserRef;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

public final class TicketDtos {

    private TicketDtos() {
    }

    public record CreateIncidentRequest(
            @NotNull LocalDate incidentDate,
            @NotBlank @Size(max = 250) @Schema(example = "Login page returns HTTP 500") String summary,
            @NotBlank @Size(max = 4000) String description,
            @NotNull @Min(0) @Schema(example = "120") Integer usersImpacted,
            @NotNull Priority priority,
            @Valid CustomerContext customerContext) {
    }

    public record CreateProblemRequest(
            @NotNull LocalDate problemDate,
            @NotBlank @Size(max = 250) String summary,
            @NotBlank @Size(max = 4000) String description,
            @NotNull @Min(0) Integer usersImpacted,
            @Schema(description = "Id of an incident in the same project") Long incidentTicketId,
            @Pattern(regexp = "L4", message = "must be L4") @Schema(example = "L4") String classification,
            @Valid CustomerContext customerContext) {
    }

    public record CreateEnhancementRequest(
            @NotNull LocalDate enhancementDate,
            @NotBlank @Size(max = 250) String summary,
            @NotBlank @Size(max = 4000) String description,
            @Valid CustomerContext customerContext) {
    }

    /**
     * Optional Phase 2 classification. Every id is validated on the server: the group must belong to the
     * customer, the application must be active in the group, the customer user must belong to the customer.
     * The customer may be omitted when a group is given. customerUserId is a customer-user association id.
     */
    public record CustomerContext(Long customerId, Long applicationGroupId, Long applicationId,
            Long customerUserId) {
    }

    public record CustomerContextView(Long customerId, String customerName, Long applicationGroupId,
            String applicationGroupName, Long applicationId, String applicationName, Long customerUserId,
            Long customerUserLoginId, String customerUserName) {
    }

    /** Type-specific fields are optional and rejected when they do not apply to the ticket type. */
    public record UpdateTicketRequest(
            @NotBlank @Size(max = 250) String summary,
            @NotBlank @Size(max = 4000) String description,
            @Min(0) Integer usersImpacted,
            Priority priority,
            Long incidentTicketId,
            @Schema(description = "Omit to leave the classification unchanged; send {} to clear it")
            @Valid CustomerContext customerContext) {
    }

    public record AssignRequest(
            @Schema(description = "Omit to assign to yourself") Long assigneeId,
            @Size(max = 1000) String comments) {
    }

    public record StatusChangeRequest(@NotNull TicketStatus status, @Size(max = 1000) String comments) {
    }

    public record ResolveRequest(@Size(max = 1000) String comments) {
    }

    public record ReopenRequest(@NotBlank @Size(max = 1000) String reason) {
    }

    public record TicketSummary(Long id, String ticketNumber, Long projectId, TicketType type, String summary,
            TicketStatus status, Priority priority, UserRef assignedTo, UserRef createdBy, Instant createdDate,
            Instant resolvedDate, Instant autoCloseDate) {
    }

    public record TicketResponse(Long id, String ticketNumber, Long projectId, TicketType type, String summary,
            String description, TicketStatus status, UserRef assignedTo, UserRef createdBy, Instant createdDate,
            UserRef updatedBy, Instant updatedDate, UserRef resolvedBy, Instant resolvedDate, Instant autoCloseDate,
            Instant closedDate, UserRef reopenedBy, Instant reopenedDate, String reopenReason,
            java.math.BigDecimal totalHours, Object details, CustomerContextView customerContext) {
    }

    public record IncidentInfo(LocalDate incidentDate, Integer usersImpacted, Priority priority) {
    }

    public record ProblemInfo(LocalDate problemDate, Integer usersImpacted, Long incidentTicketId,
            String classification) {
    }

    public record EnhancementInfo(LocalDate enhancementDate) {
    }

    public record AssignmentView(Long id, UserRef previousAssignee, UserRef newAssignee, UserRef assignedBy,
            Instant assignedDate, String comments) {
    }

    public record HistoryView(Long id, String actionType, String oldValue, String newValue, String comments,
            UserRef changedBy, Instant changedDate) {
    }
}
