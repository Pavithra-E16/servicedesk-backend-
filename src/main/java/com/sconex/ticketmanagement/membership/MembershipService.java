package com.sconex.ticketmanagement.membership;

import java.util.*;
import java.util.stream.Collectors;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.audit.AuditService;
import com.sconex.ticketmanagement.auth.AuthDtos.ProjectAccess;
import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.membership.MembershipDtos.*;
import com.sconex.ticketmanagement.notification.NotificationService;
import com.sconex.ticketmanagement.notification.NotificationType;
import com.sconex.ticketmanagement.project.ProjectRepository;
import com.sconex.ticketmanagement.role.Role;
import com.sconex.ticketmanagement.role.RoleRepository;
import com.sconex.ticketmanagement.role.Scope;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.CurrentUser;
import com.sconex.ticketmanagement.user.User;
import com.sconex.ticketmanagement.user.UserRepository;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class MembershipService {

    /** A role carrying this permission is an administrator role; only PROJECT_ADMIN_ASSIGN may grant it. */
    private static final String ADMIN_MARKER = "MEMBER_MANAGE";

    private final ProjectUserRoleRepository assignments;
    private final MembershipQueryService query;
    private final ProjectRepository projects;
    private final UserRepository users;
    private final RoleRepository roles;
    private final AccessService access;
    private final CurrentUser currentUser;
    private final AuditService audit;
    private final NotificationService notifications;
    private final TimeProvider time;
    private final com.sconex.ticketmanagement.customer.CustomerProvisioningService customerProvisioning;

    public MemberResponse add(Long projectId, AddMemberRequest request) {
        requireManage(projectId);
        User user = activeUser(request.userId());
        if (!activeRoles(projectId, user.getId()).isEmpty()) {
            throw new ApiException(ErrorCode.DUPLICATE_RESOURCE, "User is already a member of this project");
        }
        apply(projectId, user, request.roles(), "MEMBER_ADDED");
        notifications.notify(List.of(user.getId()), projectId, null, NotificationType.PROJECT_MEMBER_ADDED,
                "You were added to project " + projectCode(projectId));
        return member(projectId, user.getId());
    }

    public MemberResponse setRoles(Long projectId, Long userId, Set<String> roleCodes) {
        requireManage(projectId);
        User user = activeUser(userId);
        if (activeRoles(projectId, userId).isEmpty()) {
            throw ApiException.notFound("Project member");
        }
        apply(projectId, user, roleCodes, "MEMBER_ROLES_CHANGED");
        notifications.notify(List.of(userId), projectId, null, NotificationType.PROJECT_ROLE_CHANGED,
                "Your roles in project " + projectCode(projectId) + " are now " + new TreeSet<>(roleCodes));
        return member(projectId, userId);
    }

    public void remove(Long projectId, Long userId) {
        requireManage(projectId);
        List<ProjectUserRole> current = activeRoles(projectId, userId);
        if (current.isEmpty()) {
            throw ApiException.notFound("Project member");
        }
        requireAdminRightsFor(roles.findAllById(current.stream().map(ProjectUserRole::getRoleId).toList()));
        current.forEach(a -> a.setStatus(AssignmentStatus.INACTIVE));
        customerProvisioning.syncUserInProject(projectId, userId);
        audit.log("MEMBER_REMOVED", "USER", userId, projectId, currentUser.id(), null);
    }

    @Transactional(readOnly = true)
    public List<MemberResponse> list(Long projectId) {
        if (!access.global("PROJECT_MANAGE")) {
            access.require(projectId, "MEMBER_VIEW");
        }
        return toMembers(assignments.findByProjectIdAndStatus(projectId, AssignmentStatus.ACTIVE));
    }

    /** Users may see their own memberships; others require USER_MANAGE. */
    @Transactional(readOnly = true)
    public List<ProjectAccess> projectsOfUser(Long userId) {
        if (!userId.equals(currentUser.id())) {
            access.requireGlobal("USER_MANAGE");
        }
        return query.projectsOf(userId);
    }

    @PreAuthorize("@access.global('ROLE_MANAGE')")
    public List<String> setGlobalRoles(Long userId, Set<String> roleCodes) {
        if (userId.equals(currentUser.id())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "You cannot change your own global roles");
        }
        User user = activeUser(userId);
        List<Role> wanted = resolve(roleCodes, Scope.GLOBAL);
        sync(null, user.getId(), wanted, assignments.findByUserIdAndProjectIdIsNull(userId));
        audit.log("GLOBAL_ROLES_CHANGED", "USER", userId, null, currentUser.id(), roleCodes.toString());
        return wanted.stream().map(Role::getCode).sorted().toList();
    }

    private void apply(Long projectId, User user, Set<String> roleCodes, String auditAction) {
        List<Role> wanted = resolve(roleCodes, Scope.PROJECT);
        List<ProjectUserRole> existing = assignments.findByProjectIdAndUserId(projectId, user.getId());
        List<Long> activeIds = existing.stream().filter(a -> a.getStatus() == AssignmentStatus.ACTIVE)
                .map(ProjectUserRole::getRoleId).toList();
        // Granting or revoking an administrator role needs the global permission.
        List<Role> touched = new ArrayList<>(wanted);
        touched.addAll(roles.findAllById(activeIds));
        requireAdminRightsFor(touched);
        sync(projectId, user.getId(), wanted, existing);
        customerProvisioning.syncUserInProject(projectId, user.getId());
        audit.log(auditAction, "USER", user.getId(), projectId, currentUser.id(), roleCodes.toString());
    }

    private void sync(Long projectId, Long userId, List<Role> wanted, List<ProjectUserRole> existing) {
        Map<Long, ProjectUserRole> byRole = existing.stream()
                .collect(Collectors.toMap(ProjectUserRole::getRoleId, a -> a));
        Set<Long> wantedIds = wanted.stream().map(Role::getId).collect(Collectors.toSet());
        existing.stream().filter(a -> !wantedIds.contains(a.getRoleId()))
                .forEach(a -> a.setStatus(AssignmentStatus.INACTIVE));
        for (Long roleId : wantedIds) {
            ProjectUserRole a = byRole.get(roleId);
            if (a != null && a.getStatus() == AssignmentStatus.ACTIVE) {
                continue;
            }
            if (a == null) {
                a = new ProjectUserRole();
                a.setProjectId(projectId);
                a.setUserId(userId);
                a.setRoleId(roleId);
            }
            a.setStatus(AssignmentStatus.ACTIVE);
            a.setAssignedBy(currentUser.id());
            a.setAssignedDate(time.now());
            assignments.save(a);
        }
    }

    private List<Role> resolve(Set<String> codes, Scope scope) {
        List<Role> found = roles.findByCodeIn(codes);
        if (found.size() != codes.size() || found.stream().anyMatch(r -> r.getScope() != scope)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Roles must be existing " + scope + " roles");
        }
        return found;
    }

    private void requireAdminRightsFor(List<Role> affected) {
        if (affected.stream().anyMatch(r -> r.grants(ADMIN_MARKER))) {
            access.requireGlobal("PROJECT_ADMIN_ASSIGN");
        }
    }

    private void requireManage(Long projectId) {
        access.require(projectId, "MEMBER_MANAGE");
    }

    private User activeUser(Long userId) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("User"));
        if (!user.isActive()) {
            throw new ApiException(ErrorCode.INVALID_MEMBERSHIP, "User is inactive");
        }
        return user;
    }

    private List<ProjectUserRole> activeRoles(Long projectId, Long userId) {
        return assignments.findByProjectIdAndUserId(projectId, userId).stream()
                .filter(a -> a.getStatus() == AssignmentStatus.ACTIVE).toList();
    }

    private MemberResponse member(Long projectId, Long userId) {
        return toMembers(activeRoles(projectId, userId)).getFirst();
    }

    private List<MemberResponse> toMembers(List<ProjectUserRole> rows) {
        Map<Long, String> roleCodes = roles.findAll().stream().collect(Collectors.toMap(Role::getId, Role::getCode));
        Map<Long, List<ProjectUserRole>> byUser = rows.stream()
                .collect(Collectors.groupingBy(ProjectUserRole::getUserId, TreeMap::new, Collectors.toList()));
        return users.findAllById(byUser.keySet()).stream().map(u -> new MemberResponse(u.getId(), u.getUsername(),
                u.getFullName(), u.getEmail(), u.isActive(),
                byUser.get(u.getId()).stream()
                        .map(a -> new MemberRole(roleCodes.get(a.getRoleId()), a.getAssignedBy(), a.getAssignedDate()))
                        .toList()))
                .toList();
    }

    private String projectCode(Long projectId) {
        return projects.findById(projectId).orElseThrow().getCode();
    }
}
