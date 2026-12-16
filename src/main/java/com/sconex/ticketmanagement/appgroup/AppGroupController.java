package com.sconex.ticketmanagement.appgroup;

import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import com.sconex.ticketmanagement.appgroup.AppGroupDtos.*;
import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.common.StatusUpdateRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/projects/{projectId}")
@RequiredArgsConstructor
@Tag(name = "Applications and groups",
        description = "Applications, project-level application groups assigned to business users, and support teams")
public class AppGroupController {

    private final ApplicationService applications;
    private final ApplicationGroupService groups;
    private final SupportTeamService support;
    private final CustomerDetailService customerDetail;

    // ---- customer detail ---------------------------------------------------------------------------

    @GetMapping("/customers/{customerId}")
    @Operation(summary = "Customer with its business user, application groups, group applications, support teams and counts "
            + "(CUSTOMER_VIEW)",
            description = "Groups need APPLICATION_GROUP_VIEW; a group's support team needs "
                    + "APPLICATION_GROUP_SUPPORT_VIEW (otherwise it is null).")
    public CustomerDetailResponse customer(@PathVariable Long projectId, @PathVariable Long customerId) {
        return customerDetail.get(projectId, customerId);
    }

    // ---- applications ------------------------------------------------------------------------------

    @PostMapping("/applications")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create application (APPLICATION_CREATE)")
    public ApplicationResponse createApplication(@PathVariable Long projectId,
            @Valid @RequestBody CreateApplicationRequest request) {
        return applications.create(projectId, request);
    }

    @GetMapping("/applications")
    @Operation(summary = "Search applications (APPLICATION_VIEW)",
            description = "Optional groupId limits to one group. Sortable by id, applicationName, "
                    + "applicationCode, status, createdDate.")
    public PageResponse<ApplicationResponse> searchApplications(@PathVariable Long projectId,
            @RequestParam(required = false) String q, @RequestParam(required = false) RecordStatus status,
            @RequestParam(required = false) Long groupId, Pageable pageable) {
        return applications.search(projectId, q, status, groupId, pageable);
    }

    @GetMapping("/applications/{applicationId}")
    @Operation(summary = "Application with the groups that use it (APPLICATION_VIEW)")
    public ApplicationDetailResponse application(@PathVariable Long projectId, @PathVariable Long applicationId) {
        return applications.get(projectId, applicationId);
    }

    @PutMapping("/applications/{applicationId}")
    @Operation(summary = "Update application; the code cannot change (APPLICATION_UPDATE)")
    public ApplicationResponse updateApplication(@PathVariable Long projectId, @PathVariable Long applicationId,
            @Valid @RequestBody UpdateApplicationRequest request) {
        return applications.update(projectId, applicationId, request);
    }

    @PatchMapping("/applications/{applicationId}/status")
    @Operation(summary = "Activate or deactivate an application (APPLICATION_UPDATE)")
    public ApplicationResponse applicationStatus(@PathVariable Long projectId, @PathVariable Long applicationId,
            @Valid @RequestBody StatusUpdateRequest request) {
        return applications.setStatus(projectId, applicationId, request.status());
    }

    // ---- groups ------------------------------------------------------------------------------------

    @PostMapping("/application-groups")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a project-level application group (APPLICATION_GROUP_CREATE)",
            description = "Group code and name are unique per project (409 otherwise). customerIds is optional: the "
                    + "group is assigned to those business users straight away, all-or-nothing, and that also needs "
                    + "APPLICATION_GROUP_CUSTOMER_MANAGE.")
    public GroupResponse createGroup(@PathVariable Long projectId, @Valid @RequestBody CreateGroupRequest request) {
        return groups.create(projectId, request);
    }

    @GetMapping("/application-groups")
    @Operation(summary = "Search the project's application groups (APPLICATION_GROUP_VIEW)",
            description = "customerId keeps the groups assigned to that business user. Business users only see the "
                    + "groups assigned to them. Sortable by id, groupName, groupCode, status, createdDate.")
    public PageResponse<GroupResponse> searchGroups(@PathVariable Long projectId,
            @RequestParam(required = false) String q, @RequestParam(required = false) RecordStatus status,
            @RequestParam(required = false) Long customerId, Pageable pageable) {
        return groups.search(projectId, q, status, customerId, pageable);
    }

    // ---- assignment: group -> business users ----------------------------------------------------------

    @GetMapping("/application-groups/{groupId}/customers")
    @Operation(summary = "Business users a group is assigned to (APPLICATION_GROUP_VIEW)",
            description = "Active assignments by default; includeInactive adds the unassigned ones.")
    public List<GroupCustomerResponse> groupCustomers(@PathVariable Long projectId, @PathVariable Long groupId,
            @RequestParam(defaultValue = "false") boolean includeInactive) {
        return groups.listCustomers(projectId, groupId, includeInactive);
    }

    @PostMapping("/application-groups/{groupId}/customers")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Assign the group to one or many business users (APPLICATION_GROUP_CUSTOMER_MANAGE)",
            description = "All-or-nothing. Every customer must be in this project and ACTIVE and the group ACTIVE. "
                    + "A customer already actively assigned is a 409; an unassigned one is reactivated.")
    public List<GroupCustomerResponse> assignCustomers(@PathVariable Long projectId, @PathVariable Long groupId,
            @Valid @RequestBody AssignCustomersRequest request) {
        return groups.assignCustomers(projectId, groupId, request);
    }

    @DeleteMapping("/application-groups/{groupId}/customers/{customerId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Unassign the group from a business user (APPLICATION_GROUP_CUSTOMER_MANAGE)",
            description = "Soft unassign: the link becomes INACTIVE. Existing tickets keep their data; new tickets "
                    + "can no longer use the group for that user.")
    public void unassignCustomer(@PathVariable Long projectId, @PathVariable Long groupId,
            @PathVariable Long customerId) {
        groups.unassignCustomer(projectId, groupId, customerId);
    }

    // ---- assignment: business user -> groups ------------------------------------------------------------

    @GetMapping("/customers/{customerId}/application-groups")
    @Operation(summary = "The groups assigned to a business user (APPLICATION_GROUP_VIEW)",
            description = "Same items as the project list. Sortable by id, groupName, groupCode, status, createdDate.")
    public PageResponse<GroupResponse> listGroups(@PathVariable Long projectId, @PathVariable Long customerId,
            @RequestParam(required = false) String q, @RequestParam(required = false) RecordStatus status,
            Pageable pageable) {
        return groups.listForCustomer(projectId, customerId, q, status, pageable);
    }

    @PostMapping("/customers/{customerId}/application-groups")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Assign several existing groups to one business user (APPLICATION_GROUP_CUSTOMER_MANAGE)",
            description = "All-or-nothing, same validation and duplicate rule as assigning from the group side. "
                    + "Returns the assigned groups.")
    public List<GroupResponse> assignGroups(@PathVariable Long projectId, @PathVariable Long customerId,
            @Valid @RequestBody AssignGroupsRequest request) {
        return groups.assignGroups(projectId, customerId, request);
    }

    @DeleteMapping("/customers/{customerId}/application-groups/{groupId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Unassign a group from a business user (APPLICATION_GROUP_CUSTOMER_MANAGE)")
    public void unassignGroup(@PathVariable Long projectId, @PathVariable Long customerId,
            @PathVariable Long groupId) {
        groups.unassignGroup(projectId, customerId, groupId);
    }

    @GetMapping("/application-groups/{groupId}")
    @Operation(summary = "Group with its applications and support team (APPLICATION_GROUP_VIEW)")
    public GroupDetailResponse group(@PathVariable Long projectId, @PathVariable Long groupId) {
        return groups.get(projectId, groupId);
    }

    @PutMapping("/application-groups/{groupId}")
    @Operation(summary = "Update group name, code and description (APPLICATION_GROUP_UPDATE)")
    public GroupResponse updateGroup(@PathVariable Long projectId, @PathVariable Long groupId,
            @Valid @RequestBody UpdateGroupRequest request) {
        return groups.update(projectId, groupId, request);
    }

    @PatchMapping("/application-groups/{groupId}/status")
    @Operation(summary = "Activate or deactivate a group (APPLICATION_GROUP_UPDATE)")
    public GroupResponse groupStatus(@PathVariable Long projectId, @PathVariable Long groupId,
            @Valid @RequestBody StatusUpdateRequest request) {
        return groups.setStatus(projectId, groupId, request.status());
    }

    // ---- applications within a group ----------------------------------------------------------------

    @PostMapping("/application-groups/{groupId}/applications")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add one or more applications to a group (APPLICATION_GROUP_APPLICATION_MANAGE)",
            description = "All-or-nothing. An application already active in the group is a 409.")
    public List<GroupApplicationResponse> addApplications(@PathVariable Long projectId, @PathVariable Long groupId,
            @Valid @RequestBody AddApplicationsRequest request) {
        return groups.addApplications(projectId, groupId, request);
    }

    @GetMapping("/application-groups/{groupId}/applications")
    @Operation(summary = "Applications in a group (APPLICATION_GROUP_VIEW)")
    public List<GroupApplicationResponse> groupApplications(@PathVariable Long projectId,
            @PathVariable Long groupId, @RequestParam(defaultValue = "false") boolean includeInactive) {
        return groups.listApplications(projectId, groupId, includeInactive);
    }

    @DeleteMapping("/application-groups/{groupId}/applications/{associationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Remove an application from a group; the link is deactivated "
            + "(APPLICATION_GROUP_APPLICATION_MANAGE)")
    public void removeApplication(@PathVariable Long projectId, @PathVariable Long groupId,
            @PathVariable Long associationId) {
        groups.removeApplication(projectId, groupId, associationId);
    }

    // ---- support team --------------------------------------------------------------------------------

    @PostMapping("/application-groups/{groupId}/support-members")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add one or many support members, all-or-nothing (APPLICATION_GROUP_SUPPORT_ADD)",
            description = "Members must be active developers of the project. At most one SUPPORT_LEAD; "
                    + "409 if the group already has one.")
    public List<SupportMemberResponse> addSupport(@PathVariable Long projectId, @PathVariable Long groupId,
            @Valid @RequestBody AddSupportMembersRequest request) {
        return support.add(projectId, groupId, request);
    }

    @GetMapping("/application-groups/{groupId}/support-members")
    @Operation(summary = "The group's support team (APPLICATION_GROUP_SUPPORT_VIEW)")
    public List<SupportMemberResponse> supportMembers(@PathVariable Long projectId, @PathVariable Long groupId,
            @RequestParam(defaultValue = "false") boolean includeInactive) {
        return support.list(projectId, groupId, includeInactive);
    }

    @PutMapping("/application-groups/{groupId}/support-members/{memberId}")
    @Operation(summary = "Change a member's role; SUPPORT_LEAD replaces the current lead "
            + "(APPLICATION_GROUP_SUPPORT_UPDATE)")
    public SupportMemberResponse updateSupport(@PathVariable Long projectId, @PathVariable Long groupId,
            @PathVariable Long memberId, @Valid @RequestBody UpdateSupportMemberRequest request) {
        return support.updateRole(projectId, groupId, memberId, request);
    }

    @DeleteMapping("/application-groups/{groupId}/support-members/{memberId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Remove a member from this group only (APPLICATION_GROUP_SUPPORT_REMOVE)")
    public void removeSupport(@PathVariable Long projectId, @PathVariable Long groupId,
            @PathVariable Long memberId) {
        support.remove(projectId, groupId, memberId);
    }

    @GetMapping("/support-users/{userId}/application-groups")
    @Operation(summary = "All groups a support user belongs to (APPLICATION_GROUP_SUPPORT_VIEW)")
    public List<SupportAssignmentResponse> assignments(@PathVariable Long projectId, @PathVariable Long userId) {
        return support.assignmentsOf(projectId, userId);
    }
}
