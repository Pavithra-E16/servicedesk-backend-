package com.sconex.ticketmanagement.role;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.sconex.ticketmanagement.audit.AuditService;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.membership.ProjectUserRoleRepository;
import com.sconex.ticketmanagement.role.RoleDtos.MatrixResponse;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.CurrentUser;

class PermissionMatrixServiceTest {

    RoleRepository roles = mock(RoleRepository.class);
    PermissionRepository permissions = mock(PermissionRepository.class);
    ProjectUserRoleRepository assignments = mock(ProjectUserRoleRepository.class);
    AccessService access = mock(AccessService.class);
    AuditService audit = mock(AuditService.class);
    CurrentUser currentUser = mock(CurrentUser.class);
    PermissionMatrixService service;

    Permission customerView = perm(1, "CUSTOMER_VIEW", Scope.PROJECT, "CUSTOMERS", ActionType.VIEW, 4);
    Permission customerAdd = perm(2, "CUSTOMER_CREATE", Scope.PROJECT, "CUSTOMERS", ActionType.ADD, 1);
    Permission viewAll = perm(3, "TICKET_VIEW_ALL", Scope.PROJECT, "TICKETS", ActionType.SPECIAL, 3);
    Permission userManage = perm(4, "USER_MANAGE", Scope.GLOBAL, "USERS", ActionType.SPECIAL, 1);
    Permission unmapped = perm(5, "CUSTOM_THING", Scope.PROJECT, null, null, null);

    @BeforeEach
    void setUp() {
        service = new PermissionMatrixService(roles, permissions, assignments, access, audit, currentUser);
        when(currentUser.id()).thenReturn(7L);
        when(assignments.globalPermissions(7L)).thenReturn(Set.of("ROLE_MANAGE"));
        when(permissions.findByActiveTrueOrderByModuleOrderAscDisplayOrderAscCodeAsc())
                .thenReturn(List.of(customerAdd, customerView, viewAll, userManage, unmapped));
        when(permissions.findByCodeIn(anyCollection())).thenAnswer(i -> {
            java.util.Collection<String> codes = i.getArgument(0);
            return List.of(customerView, customerAdd, viewAll, userManage, unmapped).stream()
                    .filter(p -> codes.contains(p.getCode())).toList();
        });
    }

    @Test
    void matrixGroupsByModuleSeparatesAdvancedAndReportsSelection() {
        Role role = role(10, "BIZ", Scope.PROJECT, false, customerView, viewAll);
        when(roles.findById(10L)).thenReturn(Optional.of(role));

        MatrixResponse m = service.matrix(10L, null);

        assertTrue(m.editable());
        assertEquals(2, m.assignedCount());
        var customers = m.modules().stream().filter(x -> x.moduleCode().equals("CUSTOMERS")).findFirst().orElseThrow();
        assertEquals("SOME", customers.selectionState());
        assertEquals(List.of("CUSTOMER_CREATE", "CUSTOMER_VIEW"),
                customers.permissions().stream().map(p -> p.permissionCode()).toList());
        var tickets = m.modules().stream().filter(x -> x.moduleCode().equals("TICKETS")).findFirst().orElseThrow();
        assertTrue(tickets.permissions().isEmpty());
        assertEquals("ALL", tickets.selectionState());
        assertEquals("TICKET_VIEW_ALL", tickets.advancedPermissions().get(0).permissionCode());
        // A permission with no metadata still shows, under "Other".
        assertTrue(m.modules().stream().anyMatch(x -> x.moduleCode().equals("OTHER")));
        // A global permission is not selectable on a project role.
        var users = m.modules().stream().filter(x -> x.moduleCode().equals("USERS")).findFirst().orElseThrow();
        assertFalse(users.advancedPermissions().get(0).selectable());
    }

    @Test
    void saveReplacesTheSetAndAuditsAddedAndRemoved() {
        Role role = role(10, "BIZ", Scope.PROJECT, false, customerView);
        when(roles.findById(10L)).thenReturn(Optional.of(role));
        when(roles.saveAndFlush(role)).thenReturn(role);

        service.apply(10L, null, Set.of("CUSTOMER_CREATE", "TICKET_VIEW_ALL"));

        assertEquals(Set.of("CUSTOMER_CREATE", "TICKET_VIEW_ALL"),
                role.getPermissions().stream().map(Permission::getCode).collect(java.util.stream.Collectors.toSet()));
        verify(audit).log(eq("ROLE_PERMISSIONS_CHANGED"), eq("ROLE"), eq(10L), isNull(), eq(7L),
                eq("role=BIZ; added=[CUSTOMER_CREATE, TICKET_VIEW_ALL]; removed=[CUSTOMER_VIEW]"));
    }

    @Test
    void roleManageGuardAppliesToGlobalRolesOnly() {
        Permission roleManage = perm(6, "ROLE_MANAGE", Scope.GLOBAL, "ROLES", ActionType.SPECIAL, 1);
        Role projectRole = role(11, "PROJECT_ADMIN", Scope.PROJECT, true, customerView, roleManage);
        when(roles.findById(11L)).thenReturn(Optional.of(projectRole));
        when(roles.saveAndFlush(projectRole)).thenReturn(projectRole);

        service.apply(11L, null, Set.of("CUSTOMER_VIEW"));

        // Saving works, and the global permission the role already holds is kept (the menus depend on it).
        assertEquals(Set.of(customerView, roleManage), projectRole.getPermissions());
    }

    @Test
    void unknownCodeIsRejectedBeforeAnythingChanges() {
        Role role = role(10, "BIZ", Scope.PROJECT, false, customerView);
        when(roles.findById(10L)).thenReturn(Optional.of(role));

        ApiException e = assertThrows(ApiException.class,
                () -> service.apply(10L, null, Set.of("CUSTOMER_VIEW", "NOPE")));

        assertEquals(ErrorCode.VALIDATION_FAILED, e.code());
        assertEquals(Set.of(customerView), role.getPermissions());
        verifyNoInteractions(audit);
        verify(roles, never()).saveAndFlush(any());
    }

    @Test
    void protectedGlobalRoleAndProjectScopeRulesAreEnforced() {
        Role superAdmin = role(1, "SUPER_ADMIN", Scope.GLOBAL, true);
        Role project = role(2, "PRJ", Scope.PROJECT, false);
        Role global = role(3, "GLB", Scope.GLOBAL, false);
        when(roles.findById(1L)).thenReturn(Optional.of(superAdmin));
        when(roles.findById(2L)).thenReturn(Optional.of(project));
        when(roles.findById(3L)).thenReturn(Optional.of(global));

        assertEquals(ErrorCode.ACCESS_DENIED, assertThrows(ApiException.class,
                () -> service.apply(1L, null, Set.of("CUSTOMER_VIEW"))).code());
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(ApiException.class,
                () -> service.apply(2L, null, Set.of("USER_MANAGE"))).code());
        // A global role takes no project id; a project role validates the project context.
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(ApiException.class,
                () -> service.matrix(3L, 99L)).code());
        service.matrix(2L, 99L);
        verify(access).context(99L);
        verifyNoInteractions(audit);
    }

    @Test
    void callerCannotGrantAGlobalPermissionTheyDoNotHold() {
        Role global = role(3, "GLB", Scope.GLOBAL, false);
        when(roles.findById(3L)).thenReturn(Optional.of(global));

        assertEquals(ErrorCode.ACCESS_DENIED, assertThrows(ApiException.class,
                () -> service.apply(3L, null, Set.of("USER_MANAGE"))).code());

        when(assignments.globalPermissions(7L)).thenReturn(Set.of("ROLE_MANAGE", "USER_MANAGE"));
        service.apply(3L, null, Set.of("USER_MANAGE"));
        verify(audit).log(eq("ROLE_PERMISSIONS_CHANGED"), eq("ROLE"), eq(3L), isNull(), eq(7L), contains("added=[USER_MANAGE]"));
    }

    @Test
    void specialPermissionsAreNotImpliedByOthers() {
        Role role = role(10, "BIZ", Scope.PROJECT, false);
        when(roles.findById(10L)).thenReturn(Optional.of(role));

        service.apply(10L, null, Set.of("CUSTOMER_VIEW"));

        assertEquals(Set.of("CUSTOMER_VIEW"),
                role.getPermissions().stream().map(Permission::getCode).collect(java.util.stream.Collectors.toSet()));
    }

    private static Role role(long id, String code, Scope scope, boolean system, Permission... held) {
        Role r = new Role();
        ReflectionTestUtils.setField(r, "id", id);
        r.setCode(code);
        r.setName(code);
        r.setScope(scope);
        r.setSystemRole(system);
        r.getPermissions().addAll(List.of(held));
        return r;
    }

    private static Permission perm(long id, String code, Scope scope, String module, ActionType action, Integer order) {
        Permission p = new Permission();
        ReflectionTestUtils.setField(p, "id", id);
        ReflectionTestUtils.setField(p, "code", code);
        ReflectionTestUtils.setField(p, "scope", scope);
        ReflectionTestUtils.setField(p, "moduleCode", module);
        ReflectionTestUtils.setField(p, "moduleName", module);
        ReflectionTestUtils.setField(p, "actionType", action);
        ReflectionTestUtils.setField(p, "displayOrder", order);
        ReflectionTestUtils.setField(p, "moduleOrder", module == null ? null : (int) id);
        ReflectionTestUtils.setField(p, "active", true);
        return p;
    }
}
