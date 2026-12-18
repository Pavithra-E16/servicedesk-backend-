package com.sconex.ticketmanagement.role;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.audit.AuditService;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.membership.AssignmentStatus;
import com.sconex.ticketmanagement.membership.ProjectUserRoleRepository;
import com.sconex.ticketmanagement.role.RoleDtos.*;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.CurrentUser;
import lombok.RequiredArgsConstructor;

/**
 * Builds the role/permission matrix from permission metadata and saves a role's permission set.
 *
 * <p>Roles and their permissions are global data (one {@code role_permissions} row set per role, shared by
 * every project that uses the role). The optional project id therefore does not create a per-project override:
 * it validates that the caller can see that project, and reports how many members of it hold the role.
 */
@Service
@RequiredArgsConstructor
@Transactional
@PreAuthorize("@access.global('ROLE_MANAGE')")
public class PermissionMatrixService {

    static final String OTHER = "OTHER";

    /** Admin roles only view tickets; they can never be given these create and edit permissions. */
    static final Set<String> VIEW_ONLY_TICKET_ROLES = Set.of("SUPER_ADMIN", "PROJECT_ADMIN");
    static final Set<String> ADMIN_EXCLUDED_TICKET_PERMISSIONS = Set.of("TICKET_CREATE_INCIDENT",
            "TICKET_CREATE_PROBLEM", "TICKET_CREATE_ENHANCEMENT", "TICKET_UPDATE");

    private final RoleRepository roles;
    private final PermissionRepository permissions;
    private final ProjectUserRoleRepository assignments;
    private final AccessService access;
    private final AuditService audit;
    private final CurrentUser currentUser;

    @Transactional(readOnly = true)
    public MatrixResponse matrix(Long roleId, Long projectId) {
        Role role = find(roleId);
        checkProject(role, projectId);
        return build(role, projectId);
    }

    /** Replaces the role's permissions with exactly the submitted set and returns the saved matrix. */
    public MatrixResponse save(Long roleId, Long projectId, Set<String> codes) {
        Role role = apply(roleId, projectId, codes);
        return build(role, projectId);
    }

    /** The transactional core, also used by the original PUT /roles/{id}/permissions. */
    public Role apply(Long roleId, Long projectId, Set<String> requested) {
        Role role = find(roleId);
        checkProject(role, projectId);
        requireEditable(role);

        Set<String> codes = new LinkedHashSet<>(requested); // duplicates collapse safely
        List<Permission> found = permissions.findByCodeIn(codes);
        if (found.size() != codes.size()) {
            Set<String> known = found.stream().map(Permission::getCode).collect(Collectors.toSet());
            Set<String> unknown = new TreeSet<>(codes);
            unknown.removeAll(known);
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Unknown permission code: " + unknown);
        }
        if (VIEW_ONLY_TICKET_ROLES.contains(role.getCode())) {
            Set<String> forbidden = new TreeSet<>(codes);
            forbidden.retainAll(ADMIN_EXCLUDED_TICKET_PERMISSIONS);
            if (!forbidden.isEmpty()) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED,
                        role.getCode() + " can only view tickets and cannot hold " + forbidden);
            }
        }
        Set<String> before = role.getPermissions().stream().map(Permission::getCode)
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> added = new TreeSet<>(codes);
        added.removeAll(before);
        Set<String> removed = new TreeSet<>(before);
        removed.removeAll(codes);

        if (role.getScope() == Scope.PROJECT && found.stream().anyMatch(p -> p.getScope() == Scope.GLOBAL)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "A project role cannot hold global permissions");
        }
        for (Permission p : found) {
            if (added.contains(p.getCode()) && !p.isActive()) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "Permission " + p.getCode() + " is not active");
            }
        }
        // No privilege escalation: a caller may only hand out global permissions they hold themselves.
        Set<String> mine = assignments.globalPermissions(currentUser.id());
        for (Permission p : found) {
            if (added.contains(p.getCode()) && p.getScope() == Scope.GLOBAL && !mine.contains(p.getCode())) {
                throw new ApiException(ErrorCode.ACCESS_DENIED,
                        "You cannot grant " + p.getCode() + " because you do not hold it");
            }
        }
        // Guard against locking every administrator out of role management. ROLE_MANAGE is global, so only global
        // roles are guarded; a project role never needs it.
        if (role.isSystemRole() && role.getScope() == Scope.GLOBAL && role.grants("ROLE_MANAGE")
                && !codes.contains("ROLE_MANAGE")) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "ROLE_MANAGE cannot be removed from this role");
        }

        // The matrix does not offer global permissions on a project role, so a save never sends them. The ones the
        // role already holds are kept, otherwise saving PROJECT_ADMIN would silently drop the menus built from them.
        List<Permission> keep = new ArrayList<>(found);
        if (role.getScope() == Scope.PROJECT) {
            role.getPermissions().stream().filter(p -> p.getScope() == Scope.GLOBAL && !codes.contains(p.getCode()))
                    .forEach(keep::add);
        }
        removed.removeAll(keep.stream().map(Permission::getCode).collect(Collectors.toSet()));
        role.getPermissions().clear();
        role.getPermissions().addAll(keep);
        roles.saveAndFlush(role);
        audit.log("ROLE_PERMISSIONS_CHANGED", "ROLE", roleId, projectId, currentUser.id(),
                "role=" + role.getCode() + "; added=" + added + "; removed=" + removed);
        return role;
    }

    // ---- matrix assembly -----------------------------------------------------------------------------

    private MatrixResponse build(Role role, Long projectId) {
        Set<String> assigned = role.getPermissions().stream().map(Permission::getCode).collect(Collectors.toSet());
        boolean editable = !isProtected(role);
        Map<String, List<Permission>> byModule = new LinkedHashMap<>();
        List<Permission> all = new ArrayList<>(permissions.findByActiveTrueOrderByModuleOrderAscDisplayOrderAscCodeAsc());
        all.sort(Comparator.comparing((Permission p) -> p.getModuleOrder() == null ? Integer.MAX_VALUE : p.getModuleOrder())
                .thenComparing(p -> p.getDisplayOrder() == null ? Integer.MAX_VALUE : p.getDisplayOrder())
                .thenComparing(Permission::getCode));
        for (Permission p : all) {
            byModule.computeIfAbsent(moduleOf(p), k -> new ArrayList<>()).add(p);
        }
        List<MatrixModule> modules = new ArrayList<>();
        for (List<Permission> group : byModule.values()) {
            Permission first = group.get(0);
            List<MatrixPermission> basic = new ArrayList<>();
            List<MatrixPermission> advanced = new ArrayList<>();
            int held = 0;
            for (Permission p : group) {
                boolean has = assigned.contains(p.getCode());
                held += has ? 1 : 0;
                boolean selectable = editable && (role.getScope() == Scope.GLOBAL || p.getScope() == Scope.PROJECT)
                        && !(VIEW_ONLY_TICKET_ROLES.contains(role.getCode())
                                && ADMIN_EXCLUDED_TICKET_PERMISSIONS.contains(p.getCode()));
                MatrixPermission view = new MatrixPermission(p.getCode(), nameOf(p), p.getDescription(),
                        actionOf(p), p.getScope(), has, selectable);
                (actionOf(p) == ActionType.SPECIAL ? advanced : basic).add(view);
            }
            basic.sort(Comparator.comparingInt(m -> m.action().ordinal()));
            String state = held == 0 ? "NONE" : held == group.size() ? "ALL" : "SOME";
            modules.add(new MatrixModule(moduleOf(first), first.getModuleName() == null ? "Other" : first.getModuleName(),
                    first.getModuleGroup() == null ? "Other" : first.getModuleGroup(), state, basic, advanced));
        }
        long members = projectId == null ? 0
                : assignments.countByProjectIdAndRoleIdAndStatus(projectId, role.getId(), AssignmentStatus.ACTIVE);
        return new MatrixResponse(role.getId(), role.getCode(), role.getName(), role.getScope(), role.isSystemRole(),
                editable, editable ? null : "The " + role.getCode() + " role is protected and cannot be changed",
                projectId, role.getScope() == Scope.PROJECT, members, assigned.size(), modules);
    }

    private static String moduleOf(Permission p) {
        return p.getModuleCode() == null ? OTHER : p.getModuleCode();
    }

    private static String nameOf(Permission p) {
        return p.getPermissionName() == null ? p.getCode() : p.getPermissionName();
    }

    private static ActionType actionOf(Permission p) {
        return p.getActionType() == null ? ActionType.SPECIAL : p.getActionType();
    }

    // ---- rules -----------------------------------------------------------------------------------------

    /** The built-in global role (SUPER_ADMIN) can never be edited through the API. */
    private static boolean isProtected(Role role) {
        return role.isSystemRole() && role.getScope() == Scope.GLOBAL;
    }

    private static void requireEditable(Role role) {
        if (isProtected(role)) {
            throw new ApiException(ErrorCode.ACCESS_DENIED,
                    "The " + role.getCode() + " role is protected and cannot be changed");
        }
    }

    /** A project id must be a project the caller can reach, and only makes sense for a project role. */
    private void checkProject(Role role, Long projectId) {
        if (projectId == null) {
            return;
        }
        if (role.getScope() == Scope.GLOBAL) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                    "A global role is not tied to a project; omit projectId");
        }
        access.context(projectId);
    }

    private Role find(Long id) {
        return roles.findById(id).orElseThrow(() -> ApiException.notFound("Role"));
    }
}
