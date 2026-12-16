package com.sconex.ticketmanagement.role;

import java.util.List;
import java.util.Set;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class RoleDtos {

    private RoleDtos() {
    }

    public record CreateRoleRequest(@NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{2,49}$") String code,
            @NotBlank @Size(max = 100) String name, @Size(max = 500) String description, @NotNull Scope scope) {
    }

    public record UpdateRoleRequest(@NotBlank @Size(max = 100) String name, @Size(max = 500) String description) {
    }

    /** "permissions" is the original field; "permissionCodes" is the Phase 3 name. Either may be sent. */
    public record PermissionsRequest(Set<@NotBlank String> permissions, Set<@NotBlank String> permissionCodes,
            Long projectId) {

        public Set<String> codes() {
            Set<String> all = new java.util.LinkedHashSet<>();
            if (permissions != null) {
                all.addAll(permissions);
            }
            if (permissionCodes != null) {
                all.addAll(permissionCodes);
            }
            return all;
        }

        public boolean present() {
            return permissions != null || permissionCodes != null;
        }
    }

    public record MatrixSaveRequest(@NotNull Long roleId, Long projectId, @NotNull Set<@NotBlank String> permissionCodes) {
    }

    public record RoleResponse(Long id, String code, String name, String description, Scope scope,
            boolean systemRole, List<String> permissions) {

        static RoleResponse of(Role r) {
            return new RoleResponse(r.getId(), r.getCode(), r.getName(), r.getDescription(), r.getScope(),
                    r.isSystemRole(), r.getPermissions().stream().map(Permission::getCode).sorted().toList());
        }
    }

    public record PermissionResponse(String code, String description, Scope scope, String moduleCode,
            String moduleName, String permissionName, ActionType action, boolean active) {
    }

    public record MatrixPermission(String permissionCode, String permissionName, String description,
            ActionType action, Scope scope, boolean assigned, boolean selectable) {
    }

    /** selectionState: ALL, SOME or NONE, so the UI can tick or half-tick the module checkbox. */
    public record MatrixModule(String moduleCode, String moduleName, String moduleGroup, String selectionState,
            List<MatrixPermission> permissions, List<MatrixPermission> advancedPermissions) {
    }

    public record MatrixResponse(Long roleId, String roleCode, String roleName, Scope roleScope, boolean systemRole,
            boolean editable, String readOnlyReason, Long projectId, boolean affectsAllProjects,
            long projectMemberCount, int assignedCount, List<MatrixModule> modules) {
    }
}
