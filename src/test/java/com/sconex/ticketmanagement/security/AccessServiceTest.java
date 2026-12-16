package com.sconex.ticketmanagement.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.membership.ProjectUserRoleRepository;
import com.sconex.ticketmanagement.project.Project;
import com.sconex.ticketmanagement.project.ProjectRepository;
import com.sconex.ticketmanagement.project.ProjectStatus;

@ExtendWith(MockitoExtension.class)
class AccessServiceTest {

    @Mock ProjectUserRoleRepository assignments;
    @Mock ProjectRepository projects;
    @Mock CurrentUser currentUser;
    @InjectMocks AccessService access;

    @BeforeEach
    void user() {
        when(currentUser.id()).thenReturn(1L);
    }

    private void memberships(Set<String> global, Set<String> project) {
        when(assignments.globalPermissions(1L)).thenReturn(global);
        when(assignments.projectPermissions(1L, 5L)).thenReturn(project);
    }

    private void projectIs(ProjectStatus status) {
        Project p = new Project();
        p.setId(5L);
        p.setStatus(status);
        when(projects.findById(5L)).thenReturn(Optional.of(p));
    }

    private ErrorCode codeOf(String permission) {
        return assertThrows(ApiException.class, () -> access.require(5L, permission)).code();
    }

    @Test
    void nonMembersAreRejectedBeforeTheProjectIsLookedUp() {
        memberships(Set.of(), Set.of());
        assertEquals(ErrorCode.PROJECT_ACCESS_DENIED, codeOf("TICKET_VIEW_ALL"));
        verifyNoInteractions(projects);
    }

    @Test
    void inactiveProjectIsRejected() {
        memberships(Set.of(), Set.of("PROJECT_VIEW"));
        projectIs(ProjectStatus.INACTIVE);
        assertEquals(ErrorCode.PROJECT_INACTIVE, codeOf("PROJECT_VIEW"));
    }

    @Test
    void membershipWithoutThePermissionIsDenied() {
        memberships(Set.of(), Set.of("PROJECT_VIEW"));
        projectIs(ProjectStatus.ACTIVE);
        assertEquals(ErrorCode.ACCESS_DENIED, codeOf("MEMBER_MANAGE"));
    }

    @Test
    void globalAndProjectPermissionsAreCombined() {
        memberships(Set.of("PROJECT_VIEW"), Set.of("TICKET_RESOLVE"));
        projectIs(ProjectStatus.ACTIVE);
        assertTrue(access.require(5L, "TICKET_RESOLVE").has("PROJECT_VIEW"));
    }
}
