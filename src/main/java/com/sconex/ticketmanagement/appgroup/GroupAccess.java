package com.sconex.ticketmanagement.appgroup;

import org.springframework.stereotype.Component;

import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.customer.CustomerAccess;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.security.ProjectContext;
import lombok.RequiredArgsConstructor;

/**
 * Loads application groups only through the project. Groups are project level: callers who see every customer see
 * every group, everybody else (business users) sees only the groups actively assigned to one of their customers.
 * Unknown and invisible ids both answer 404.
 */
@Component
@RequiredArgsConstructor
public class GroupAccess {

    private final ApplicationGroupRepository groups;
    private final CustomerApplicationGroupRepository assignments;
    private final CustomerAccess customerAccess;

    public ApplicationGroup load(ProjectContext ctx, Long groupId) {
        ApplicationGroup g = groups.findByIdAndProjectId(groupId, ctx.projectId())
                .orElseThrow(() -> ApiException.notFound("Application group"));
        var visible = customerAccess.visibility(ctx);
        if (visible.restricted()
                && assignments.countActiveAssignments(g.getId(), visible.queryIds(), RecordStatus.ACTIVE) == 0) {
            throw ApiException.notFound("Application group");
        }
        return g;
    }

    /** An active group, for operations that add or change children. */
    public ApplicationGroup loadActive(ProjectContext ctx, Long groupId) {
        ApplicationGroup g = load(ctx, groupId);
        requireActive(g);
        return g;
    }

    public static void requireActive(ApplicationGroup g) {
        if (g.getStatus() != RecordStatus.ACTIVE) {
            throw new ApiException(ErrorCode.INACTIVE_RESOURCE, "Application group is inactive");
        }
    }
}
