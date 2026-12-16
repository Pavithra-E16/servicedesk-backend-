package com.sconex.ticketmanagement.role;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import com.sconex.ticketmanagement.role.RoleDtos.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@Tag(name = "Roles and permissions", description = "Changes require global permission ROLE_MANAGE")
public class RoleController {

    private final RoleService service;
    private final PermissionMatrixService matrix;

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    public RoleResponse create(@Valid @RequestBody CreateRoleRequest request) {
        return service.create(request);
    }

    @GetMapping("/roles")
    @Operation(summary = "List roles with their permissions")
    public List<RoleResponse> list() {
        return service.list();
    }

    @PutMapping("/roles/{roleId}")
    public RoleResponse update(@PathVariable Long roleId, @Valid @RequestBody UpdateRoleRequest request) {
        return service.update(roleId, request);
    }

    @DeleteMapping("/roles/{roleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a custom role; 409 for system roles or roles still assigned")
    public void delete(@PathVariable Long roleId) {
        service.delete(roleId);
    }

    @GetMapping("/roles/{roleId}/permissions")
    public List<String> permissions(@PathVariable Long roleId) {
        return service.permissionsOf(roleId);
    }

    @PutMapping("/roles/{roleId}/permissions")
    @Operation(summary = "Replace a role's permissions (body: permissionCodes or permissions, optional projectId)")
    public RoleResponse setPermissions(@PathVariable Long roleId, @Valid @RequestBody PermissionsRequest request) {
        return service.setPermissions(roleId, request);
    }

    @GetMapping("/permissions/matrix")
    @Operation(summary = "Permission matrix for a role: modules, actions, advanced permissions, what is assigned")
    public MatrixResponse matrix(@RequestParam Long roleId, @RequestParam(required = false) Long projectId) {
        return matrix.matrix(roleId, projectId);
    }

    @PutMapping("/permissions/matrix")
    @Operation(summary = "Save the exact permission set of a role and return the updated matrix")
    public MatrixResponse saveMatrix(@Valid @RequestBody MatrixSaveRequest request) {
        return matrix.save(request.roleId(), request.projectId(), request.permissionCodes());
    }

    @GetMapping("/permissions")
    public List<PermissionResponse> allPermissions() {
        return service.allPermissions();
    }
}
