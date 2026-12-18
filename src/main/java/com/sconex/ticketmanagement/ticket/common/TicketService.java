package com.sconex.ticketmanagement.ticket.common;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.common.Batches;
import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.common.Pages;
import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.membership.ProjectUserRoleRepository;
import com.sconex.ticketmanagement.notification.NotificationService;
import com.sconex.ticketmanagement.notification.NotificationType;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.ProjectContext;
import com.sconex.ticketmanagement.ticket.common.TicketAccess.ScopedTicket;
import com.sconex.ticketmanagement.ticket.common.TicketDtos.*;
import com.sconex.ticketmanagement.ticket.history.TicketHistoryService;
import com.sconex.ticketmanagement.ticket.numbering.TicketNumberGeneratorService;
import com.sconex.ticketmanagement.user.UserDirectory;
import com.sconex.ticketmanagement.worklog.WorklogRepository;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class TicketService {

    private final TicketRepository tickets;
    private final IncidentDetailRepository incidents;
    private final ProblemDetailRepository problems;
    private final EnhancementDetailRepository enhancements;
    private final WorklogRepository worklogs;
    private final ProjectUserRoleRepository assignments;
    private final TicketNumberGeneratorService numbering;
    private final TicketAccess ticketAccess;
    private final AccessService access;
    private final TicketHistoryService history;
    private final NotificationService notifications;
    private final UserDirectory directory;
    private final TimeProvider time;
    private final com.sconex.ticketmanagement.common.DeletionGuard guard;
    private final com.sconex.ticketmanagement.appgroup.TicketCustomerLinks customerLinks;

    public TicketResponse createIncident(Long projectId, CreateIncidentRequest r) {
        ProjectContext ctx = access.require(projectId, "TICKET_CREATE_INCIDENT");
        requireNotFuture(ctx, r.incidentDate());
        Ticket t = create(ctx, TicketType.INCIDENT, r.summary(), r.description(), r.customerContext());
        IncidentDetail d = new IncidentDetail();
        d.setTicketId(t.getId());
        d.setIncidentDate(r.incidentDate());
        d.setUsersImpacted(r.usersImpacted());
        d.setPriority(r.priority());
        incidents.save(d);
        return response(t);
    }

    public TicketResponse createProblem(Long projectId, CreateProblemRequest r) {
        ProjectContext ctx = access.require(projectId, "TICKET_CREATE_PROBLEM");
        requireNotFuture(ctx, r.problemDate());
        requireIncidentInProject(ctx, r.incidentTicketId());
        Ticket t = create(ctx, TicketType.PROBLEM, r.summary(), r.description(), r.customerContext());
        ProblemDetail d = new ProblemDetail();
        d.setTicketId(t.getId());
        d.setProjectId(projectId);
        d.setProblemDate(r.problemDate());
        d.setUsersImpacted(r.usersImpacted());
        d.setIncidentTicketId(r.incidentTicketId());
        d.setClassification("L4");
        problems.save(d);
        return response(t);
    }

    public TicketResponse createEnhancement(Long projectId, CreateEnhancementRequest r) {
        ProjectContext ctx = access.require(projectId, "TICKET_CREATE_ENHANCEMENT");
        Ticket t = create(ctx, TicketType.ENHANCEMENT, r.summary(), r.description(), r.customerContext());
        EnhancementDetail d = new EnhancementDetail();
        d.setTicketId(t.getId());
        d.setEnhancementDate(r.enhancementDate());
        enhancements.save(d);
        return response(t);
    }

    private Ticket create(ProjectContext ctx, TicketType type, String summary, String description,
            CustomerContext customerContext) {
        CustomerContext classification = customerLinks.resolve(ctx, customerContext);
        var number = numbering.next(ctx.project());
        Ticket t = new Ticket();
        t.setProjectId(ctx.projectId());
        t.setSequenceNumber(number.sequence());
        t.setTicketNumber(number.value());
        t.setTicketType(type);
        t.setSummary(summary.trim());
        t.setDescription(description);
        t.setStatus(TicketStatus.NEW);
        applyClassification(t, classification);
        t.setCreatedBy(ctx.userId());
        t.setCreatedDate(time.now());
        tickets.saveAndFlush(t);
        history.record(t, "CREATED", null, t.getTicketNumber(), null, ctx.userId());
        List<Long> recipients = new ArrayList<>(
                assignments.usersWithPermission(ctx.projectId(), "TICKET_ASSIGN_OTHERS"));
        recipients.add(ctx.userId());
        notifications.notify(recipients, ctx.projectId(), t.getId(), NotificationType.TICKET_CREATED,
                t.getTicketNumber() + " was created: " + t.getSummary());
        return t;
    }

    /**
     * Soft delete (TICKET_DELETE): the row, its history, worklogs and attachments stay in the database and the ticket simply
     * disappears from every query that filters on is_deleted. Blocked while live worklogs or linked problems exist.
     */
    public void delete(Long projectId, Long ticketId) {
        com.sconex.ticketmanagement.common.DeletionGuard.requireValidId(ticketId);
        ProjectContext ctx = access.require(projectId, "TICKET_DELETE");
        Ticket t = tickets.findByIdAndProjectIdAndDeletedFalse(ticketId, projectId)
                .orElseThrow(() -> ApiException.notFound("Ticket"));
        ticketAccess.requireGroupVisible(ctx, t);
        guard.requireNoDependents("Ticket", ticketId, java.util.List.of(
                com.sconex.ticketmanagement.common.DeletionGuard.ref("worklogs",
                        "select count(*) from worklogs where ticket_id = ? and deleted = 0"),
                com.sconex.ticketmanagement.common.DeletionGuard.ref("linked problems",
                        "select count(*) from problem_details pd join tickets p on p.id = pd.ticket_id"
                                + " where pd.incident_ticket_id = ? and p.is_deleted = 0")));
        t.setDeleted(true);
        t.setUpdatedBy(ctx.userId());
        t.setUpdatedDate(time.now());
        history.record(t, "TICKET_DELETED", t.getStatus().name(), null, null, ctx.userId());
    }

    public TicketResponse update(Long projectId, Long ticketId, UpdateTicketRequest r) {
        ScopedTicket scoped = ticketAccess.load(projectId, ticketId);
        ProjectContext ctx = scoped.context();
        Ticket t = scoped.ticket();
        // The creator may edit while NEW only if they can still create this type of ticket. SUPER_ADMIN and
        // PROJECT_ADMIN no longer hold any create permission, so a NEW ticket an admin raised earlier is not
        // editable by them either.
        boolean ownNewTicket = t.getStatus() == TicketStatus.NEW && t.getCreatedBy().equals(ctx.userId())
                && ctx.has(createPermission(t.getTicketType()));
        if (!ownNewTicket) {
            ctx.require("TICKET_UPDATE");
        }
        if (t.getStatus() == TicketStatus.CLOSED) {
            throw new ApiException(ErrorCode.INVALID_TRANSITION, "A closed ticket cannot be modified");
        }
        TicketType type = t.getTicketType();
        if ((r.priority() != null && type != TicketType.INCIDENT)
                || (r.usersImpacted() != null && type == TicketType.ENHANCEMENT)
                || (r.incidentTicketId() != null && type != TicketType.PROBLEM)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Field does not apply to a " + type + " ticket");
        }
        change(t, "summary", t.getSummary(), r.summary().trim(), ctx);
        change(t, "description", t.getDescription(), r.description(), ctx);
        t.setSummary(r.summary().trim());
        t.setDescription(r.description());
        if (type == TicketType.INCIDENT) {
            IncidentDetail d = incidents.findById(ticketId).orElseThrow();
            if (r.priority() != null) {
                change(t, "priority", d.getPriority(), r.priority(), ctx);
                d.setPriority(r.priority());
            }
            if (r.usersImpacted() != null) {
                change(t, "usersImpacted", d.getUsersImpacted(), r.usersImpacted(), ctx);
                d.setUsersImpacted(r.usersImpacted());
            }
        } else if (type == TicketType.PROBLEM) {
            ProblemDetail d = problems.findById(ticketId).orElseThrow();
            if (r.usersImpacted() != null) {
                change(t, "usersImpacted", d.getUsersImpacted(), r.usersImpacted(), ctx);
                d.setUsersImpacted(r.usersImpacted());
            }
            if (r.incidentTicketId() != null && !r.incidentTicketId().equals(d.getIncidentTicketId())) {
                requireIncidentInProject(ctx, r.incidentTicketId());
                change(t, "incidentTicketId", d.getIncidentTicketId(), r.incidentTicketId(), ctx);
                d.setIncidentTicketId(r.incidentTicketId());
            }
        }
        // Re-sending the classification the ticket already has changes nothing, so it is not re-validated: a group
        // unassigned since the ticket was raised must not make the ticket uneditable. Any change is validated.
        if (r.customerContext() != null && !sameClassification(t, r.customerContext())) {
            CustomerContext next = customerLinks.resolve(ctx, r.customerContext());
            change(t, "customerId", t.getCustomerId(), next.customerId(), ctx);
            change(t, "applicationGroupId", t.getApplicationGroupId(), next.applicationGroupId(), ctx);
            change(t, "applicationId", t.getApplicationId(), next.applicationId(), ctx);
            change(t, "customerUserId", t.getCustomerUserId(), next.customerUserId(), ctx);
            applyClassification(t, next);
        }
        t.setUpdatedBy(ctx.userId());
        t.setUpdatedDate(time.now());
        tickets.saveAndFlush(t);
        return response(t);
    }

    private static String createPermission(TicketType type) {
        return switch (type) {
            case INCIDENT -> "TICKET_CREATE_INCIDENT";
            case PROBLEM -> "TICKET_CREATE_PROBLEM";
            case ENHANCEMENT -> "TICKET_CREATE_ENHANCEMENT";
        };
    }

    private static boolean sameClassification(Ticket t, CustomerContext c) {
        return Objects.equals(t.getCustomerId(), c.customerId())
                && Objects.equals(t.getApplicationGroupId(), c.applicationGroupId())
                && Objects.equals(t.getApplicationId(), c.applicationId())
                && Objects.equals(t.getCustomerUserId(), c.customerUserId());
    }

    private static void applyClassification(Ticket t, CustomerContext c) {
        t.setCustomerId(c.customerId());
        t.setApplicationGroupId(c.applicationGroupId());
        t.setApplicationId(c.applicationId());
        t.setCustomerUserId(c.customerUserId());
    }

    @Transactional(readOnly = true)
    public TicketResponse get(Long projectId, Long ticketId) {
        return response(ticketAccess.load(projectId, ticketId).ticket());
    }

    @Transactional(readOnly = true)
    public PageResponse<TicketSummary> search(Long projectId, TicketFilter filter, Pageable pageable) {
        ProjectContext ctx = access.context(projectId);
        Page<Ticket> page = find(ctx, filter, Pages.safe(pageable, Sort.by(Sort.Direction.DESC, "id"), "id",
                "ticketNumber", "createdDate", "updatedDate", "status", "ticketType", "resolvedDate"));
        return PageResponse.of(page, this::summaries);
    }

    /** Project-scoped, visibility-restricted query shared with reporting. */
    @Transactional(readOnly = true)
    public Page<Ticket> find(ProjectContext ctx, TicketFilter filter, Pageable pageable) {
        return tickets.findAll(TicketSpecifications.matching(ctx.projectId(), ticketAccess.restriction(ctx),
                filter, ZoneId.of(ctx.project().getTimeZone())), pageable);
    }

    public List<TicketSummary> summaries(List<Ticket> list) {
        var names = directory.names(list.stream()
                .flatMap(t -> Stream.of(t.getAssignedTo(), t.getCreatedBy())).filter(Objects::nonNull).toList());
        Map<Long, Priority> priorities = Batches
                .load(list.stream().filter(t -> t.getTicketType() == TicketType.INCIDENT).map(Ticket::getId).toList(),
                        incidents::findAllById)
                .stream().collect(Collectors.toMap(IncidentDetail::getTicketId, IncidentDetail::getPriority));
        return list.stream().map(t -> new TicketSummary(t.getId(), t.getTicketNumber(), t.getProjectId(),
                t.getTicketType(), t.getSummary(), t.getStatus(), priorities.get(t.getId()),
                names.ref(t.getAssignedTo()), names.ref(t.getCreatedBy()), t.getCreatedDate(), t.getResolvedDate(),
                t.getAutoCloseDate())).toList();
    }

    public TicketResponse response(Ticket t) {
        var names = directory.names(Stream
                .of(t.getAssignedTo(), t.getCreatedBy(), t.getUpdatedBy(), t.getResolvedBy(), t.getReopenedBy())
                .filter(Objects::nonNull).toList());
        Object details = switch (t.getTicketType()) {
            case INCIDENT -> incidents.findById(t.getId())
                    .map(d -> new IncidentInfo(d.getIncidentDate(), d.getUsersImpacted(), d.getPriority()))
                    .orElse(null);
            case PROBLEM -> problems.findById(t.getId())
                    .map(d -> new ProblemInfo(d.getProblemDate(), d.getUsersImpacted(), d.getIncidentTicketId(),
                            d.getClassification()))
                    .orElse(null);
            case ENHANCEMENT -> enhancements.findById(t.getId())
                    .map(d -> new EnhancementInfo(d.getEnhancementDate())).orElse(null);
        };
        BigDecimal hours = worklogs.totalForTicket(t.getProjectId(), t.getId());
        CustomerContextView classification = customerLinks.describe(t);
        return new TicketResponse(t.getId(), t.getTicketNumber(), t.getProjectId(), t.getTicketType(), t.getSummary(),
                t.getDescription(), t.getStatus(), names.ref(t.getAssignedTo()), names.ref(t.getCreatedBy()),
                t.getCreatedDate(), names.ref(t.getUpdatedBy()), t.getUpdatedDate(), names.ref(t.getResolvedBy()),
                t.getResolvedDate(), t.getAutoCloseDate(), t.getClosedDate(), names.ref(t.getReopenedBy()),
                t.getReopenedDate(), t.getReopenReason(), hours, details, classification);
    }

    private void requireNotFuture(ProjectContext ctx, java.time.LocalDate date) {
        if (date.isAfter(time.today(ctx.project().getTimeZone()))) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Date cannot be in the future");
        }
    }

    private void requireIncidentInProject(ProjectContext ctx, Long incidentId) {
        if (incidentId == null) {
            return;
        }
        boolean valid = tickets.findByIdAndProjectIdAndDeletedFalse(incidentId, ctx.projectId())
                .filter(t -> t.getTicketType() == TicketType.INCIDENT)
                .filter(t -> t.getCreatedBy().equals(ctx.userId()) || ticketAccess.canView(ctx, t))
                .isPresent();
        if (!valid) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                    "Incident reference must be an incident in this project");
        }
    }

    private void change(Ticket t, String field, Object before, Object after, ProjectContext ctx) {
        if (!Objects.equals(before, after)) {
            history.record(t, "UPDATED", String.valueOf(before), String.valueOf(after), field, ctx.userId());
        }
    }
}
