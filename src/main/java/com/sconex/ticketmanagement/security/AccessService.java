package com.sconex.ticketmanagement.security;

import java.util.HashSet;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.membership.ProjectUserRoleRepository;
import com.sconex.ticketmanagement.project.Project;
import com.sconex.ticketmanagement.project.ProjectRepository;
import com.sconex.ticketmanagement.project.ProjectStatus;
import lombok.RequiredArgsConstructor;

/** The single place where authorization decisions are made. Referenced in SpEL as {@code @access}. */
@Service("access")
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AccessService {

    private final ProjectUserRoleRepository assignments;
    private final ProjectRepository projects;
    private final CurrentUser currentUser;

    public boolean global(String permission) {
        return assignments.globalPermissions(currentUser.id()).contains(permission);
    }

    public void requireGlobal(String permission) {
        if (!global(permission)) {
            throw new ApiException(ErrorCode.ACCESS_DENIED, "Missing permission " + permission);
        }
    }

    /**
     * Validates the project context: the project exists and is active and the caller has access to it.
     * Non-members get the same answer for unknown projects, so project ids cannot be probed.
     */
    public ProjectContext context(Long projectId) {
        Long userId = currentUser.id();
        Set<String> permissions = effectivePermissions(userId, projectId);
        if (!permissions.contains("PROJECT_VIEW")) {
            throw new ApiException(ErrorCode.PROJECT_ACCESS_DENIED, "You do not have access to this project");
        }
        Project project = projects.findById(projectId).orElseThrow(() -> ApiException.notFound("Project"));
        if (project.getStatus() != ProjectStatus.ACTIVE) {
            throw new ApiException(ErrorCode.PROJECT_INACTIVE, "Project is inactive");
        }
        return new ProjectContext(project, userId, permissions);
    }

    /** The user's permissions in the project, including those of their global roles. */
    public Set<String> effectivePermissions(Long userId, Long projectId) {
        Set<String> permissions = new HashSet<>(assignments.projectPermissions(userId, projectId));
        permissions.addAll(assignments.globalPermissions(userId));
        return permissions;
    }

    public ProjectContext require(Long projectId, String permission) {
        ProjectContext ctx = context(projectId);
        ctx.require(permission);
        return ctx;
    }

    /** True only for a permission held through a role in the project itself (global roles do not count). */
    public boolean isEligibleMember(Long projectId, Long userId, String permission) {
        return assignments.usersWithPermission(projectId, permission).contains(userId);
    }
}
