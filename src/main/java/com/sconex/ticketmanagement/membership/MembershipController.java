package com.sconex.ticketmanagement.membership;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import com.sconex.ticketmanagement.auth.AuthDtos.ProjectAccess;
import com.sconex.ticketmanagement.membership.MembershipDtos.*;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class MembershipController {

    private final MembershipService service;

    @PostMapping("/projects/{projectId}/members")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add member (MEMBER_MANAGE; admin roles also need PROJECT_ADMIN_ASSIGN)")
    public MemberResponse add(@PathVariable Long projectId, @Valid @RequestBody AddMemberRequest request) {
        return service.add(projectId, request);
    }

    @GetMapping("/projects/{projectId}/members")
    @Operation(summary = "List members and roles (MEMBER_VIEW)")
    public List<MemberResponse> list(@PathVariable Long projectId) {
        return service.list(projectId);
    }

    @PutMapping("/projects/{projectId}/members/{userId}/roles")
    @Operation(summary = "Replace a member's roles (MEMBER_MANAGE)")
    public MemberResponse setRoles(@PathVariable Long projectId, @PathVariable Long userId,
            @Valid @RequestBody RolesRequest request) {
        return service.setRoles(projectId, userId, request.roles());
    }

    @DeleteMapping("/projects/{projectId}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable Long projectId, @PathVariable Long userId) {
        service.remove(projectId, userId);
    }

    @GetMapping("/users/{userId}/projects")
    @Operation(summary = "Projects, roles and permissions of a user (self or USER_MANAGE)")
    public List<ProjectAccess> projects(@PathVariable Long userId) {
        return service.projectsOfUser(userId);
    }

    @PutMapping("/users/{userId}/global-roles")
    @Operation(summary = "Replace a user's global roles (ROLE_MANAGE)")
    public List<String> globalRoles(@PathVariable Long userId, @Valid @RequestBody GlobalRolesRequest request) {
        return service.setGlobalRoles(userId, request.roles());
    }
}
