package com.sconex.ticketmanagement.role;

import java.util.List;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.audit.AuditService;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.role.RoleDtos.*;
import com.sconex.ticketmanagement.security.CurrentUser;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
@PreAuthorize("@access.global('ROLE_MANAGE')")
public class RoleService {

    private final RoleRepository roles;
    private final PermissionRepository permissions;
    private final AuditService audit;
    private final CurrentUser currentUser;
    private final com.sconex.ticketmanagement.common.DeletionGuard guard;
    private final PermissionMatrixService matrix;

    public RoleResponse create(CreateRoleRequest r) {
        if (roles.existsByCodeIgnoreCase(r.code())) {
            throw new ApiException(ErrorCode.DUPLICATE_RESOURCE, "Role code already exists");
        }
        Role role = new Role();
        role.setCode(r.code());
        role.setName(r.name());
        role.setDescription(r.description());
        role.setScope(r.scope());
        roles.save(role);
        audit.log("ROLE_CREATED", "ROLE", role.getId(), null, currentUser.id(), role.getCode());
        return RoleResponse.of(role);
    }

    public RoleResponse update(Long id, UpdateRoleRequest r) {
        Role role = find(id);
        role.setName(r.name());
        role.setDescription(r.description());
        audit.log("ROLE_UPDATED", "ROLE", id, null, currentUser.id(), role.getCode());
        return RoleResponse.of(role);
    }

    /** Deletes a custom role that nobody holds. System roles and roles with any assignment are protected. */
    public void delete(Long id) {
        com.sconex.ticketmanagement.common.DeletionGuard.requireValidId(id);
        Role role = find(id);
        if (role.isSystemRole()) {
            throw new ApiException(ErrorCode.CONSTRAINT_VIOLATION, "System roles cannot be deleted");
        }
        guard.requireNoDependents("Role", id, List.of(com.sconex.ticketmanagement.common.DeletionGuard.ref(
                "user/project assignments", "select count(*) from project_user_roles where role_id = ?")));
        roles.delete(role); // also removes its role_permissions rows
        roles.flush();
        audit.log("ROLE_DELETED", "ROLE", id, null, currentUser.id(), role.getCode());
    }

    // Any project member screen needs the role list, so listing is open to authenticated users.
    @PreAuthorize("isAuthenticated()")
    @Transactional(readOnly = true)
    public List<RoleResponse> list() {
        return roles.findAllByOrderById().stream().map(RoleResponse::of).toList();
    }

    @Transactional(readOnly = true)
    public List<String> permissionsOf(Long id) {
        return RoleResponse.of(find(id)).permissions();
    }

    @Transactional(readOnly = true)
    public List<PermissionResponse> allPermissions() {
        return permissions.findAll().stream()
                .map(p -> new PermissionResponse(p.getCode(), p.getDescription(), p.getScope(), p.getModuleCode(),
                        p.getModuleName(), p.getPermissionName(), p.getActionType(), p.isActive())).toList();
    }

    public RoleResponse setPermissions(Long id, PermissionsRequest request) {
        if (!request.present()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "permissionCodes is required");
        }
        return RoleResponse.of(matrix.apply(id, request.projectId(), request.codes()));
    }

    private Role find(Long id) {
        return roles.findById(id).orElseThrow(() -> ApiException.notFound("Role"));
    }
}
