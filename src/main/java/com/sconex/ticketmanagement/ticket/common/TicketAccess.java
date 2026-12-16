package com.sconex.ticketmanagement.ticket.common;

import java.util.Set;

import org.springframework.stereotype.Component;

import com.sconex.ticketmanagement.appgroup.SupportMemberRepository;
import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.ProjectContext;
import lombok.RequiredArgsConstructor;

/**
 * The ticket visibility rule. TICKET_VIEW_ALL sees every ticket of the project. TICKET_VIEW_GROUP sees
 * tickets of the application groups the user actively supports, plus tickets assigned to or created by the
 * user. TICKET_VIEW_OWN sees tickets created by the user.
 */
@Component
@RequiredArgsConstructor
public class TicketAccess {

    private static final String VIEW_ALL = "TICKET_VIEW_ALL";
    private static final String VIEW_GROUP = "TICKET_VIEW_GROUP";
    private static final String VIEW_OWN = "TICKET_VIEW_OWN";

    /**
     * The TICKET_VIEW_GROUP rule as a JPQL condition on a Ticket aliased {@code t} with a {@code :viewer}
     * parameter. TicketSpecifications and DashboardRepository express the same rule in their own query
     * languages, so change all three together.
     */
    public static final String GROUP_VISIBLE_JPQL = "(t.createdBy = :viewer or t.assignedTo = :viewer"
            + " or t.applicationGroupId in (select s.applicationGroupId from SupportMember s"
            + " where s.supportUserId = :viewer and s.projectId = t.projectId"
            + " and s.status = com.sconex.ticketmanagement.common.RecordStatus.ACTIVE))";

    private final AccessService access;
    private final TicketRepository tickets;
    private final SupportMemberRepository supportMembers;

    /** What a caller without TICKET_VIEW_ALL is limited to. */
    public record Restriction(Long userId, boolean includeSupportGroups) {
    }

    public ScopedTicket load(Long projectId, Long ticketId) {
        ProjectContext ctx = access.context(projectId);
        Ticket ticket = tickets.findByIdAndProjectIdAndDeletedFalse(ticketId, projectId)
                .filter(t -> canView(ctx, t))
                .orElseThrow(() -> ApiException.notFound("Ticket"));
        return new ScopedTicket(ctx, ticket);
    }

    /** Null when the caller may see every ticket. Refuses callers who hold no view permission at all. */
    public Restriction restriction(ProjectContext ctx) {
        if (ctx.has(VIEW_ALL)) {
            return null;
        }
        if (ctx.has(VIEW_GROUP)) {
            return new Restriction(ctx.userId(), true);
        }
        ctx.require(VIEW_OWN);
        return new Restriction(ctx.userId(), false);
    }

    /**
     * The caller's id when the support-group rule limits what they see, otherwise null. Used by the
     * aggregate and worklog queries, which only narrow their results for such callers.
     */
    public Long groupViewer(ProjectContext ctx) {
        return groupRestricted(ctx.permissions()) ? ctx.userId() : null;
    }

    public boolean canView(ProjectContext ctx, Ticket t) {
        if (ctx.has(VIEW_ALL)) {
            return true;
        }
        if (ctx.has(VIEW_GROUP)) {
            return visibleToSupporter(ctx.userId(), t);
        }
        return ctx.has(VIEW_OWN) && t.getCreatedBy().equals(ctx.userId());
    }

    /** 404 for a ticket hidden by the support-group rule, for actions that do not go through {@link #load}. */
    public void requireGroupVisible(ProjectContext ctx, Ticket t) {
        if (groupRestricted(ctx.permissions()) && !visibleToSupporter(ctx.userId(), t)) {
            throw ApiException.notFound("Ticket");
        }
    }

    /** True when the support-group rule limits what this user, not necessarily the caller, sees. */
    public boolean isGroupRestricted(Long userId, Long projectId) {
        return groupRestricted(access.effectivePermissions(userId, projectId));
    }

    /** False only when the support-group rule hides the ticket from this user. */
    public boolean mayBeToldAbout(Long userId, Long projectId, Long ticketId) {
        return !isGroupRestricted(userId, projectId)
                || tickets.findById(ticketId).map(t -> visibleToSupporter(userId, t)).orElse(false);
    }

    private static boolean groupRestricted(Set<String> permissions) {
        return permissions.contains(VIEW_GROUP) && !permissions.contains(VIEW_ALL);
    }

    private boolean visibleToSupporter(Long userId, Ticket t) {
        return t.getCreatedBy().equals(userId) || userId.equals(t.getAssignedTo())
                || (t.getApplicationGroupId() != null && supportMembers
                        .findByApplicationGroupIdAndSupportUserId(t.getApplicationGroupId(), userId)
                        .filter(m -> m.getStatus() == RecordStatus.ACTIVE).isPresent());
    }

    public record ScopedTicket(ProjectContext context, Ticket ticket) {
    }
}
