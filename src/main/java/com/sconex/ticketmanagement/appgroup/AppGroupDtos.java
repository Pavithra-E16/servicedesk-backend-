package com.sconex.ticketmanagement.appgroup;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.customer.CustomerDtos.CustomerResponse;
import com.sconex.ticketmanagement.customer.CustomerDtos.CustomerUserResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

public final class AppGroupDtos {

    private AppGroupDtos() {
    }

    public static final String CODE_REGEX = "^[A-Za-z0-9._-]{2,30}$";
    public static final String CODE_MESSAGE = "must be 2-30 letters, digits, '.', '_' or '-'";

    // ---- applications -------------------------------------------------------------------------------

    public record CreateApplicationRequest(
            @NotBlank @Size(max = 150) @Schema(example = "Customer Portal") String applicationName,
            @NotBlank @Pattern(regexp = CODE_REGEX, message = CODE_MESSAGE) @Schema(example = "CUST-PORTAL")
            String applicationCode,
            @Size(max = 1000) String description) {
    }

    /** The application code is permanent. */
    public record UpdateApplicationRequest(
            @NotBlank @Size(max = 150) String applicationName,
            @Size(max = 1000) String description) {
    }

    public record ApplicationResponse(Long id, Long projectId, String applicationName, String applicationCode,
            String description, RecordStatus status, Long createdBy, Instant createdDate, Long updatedBy,
            Instant updatedDate) {

        public static ApplicationResponse of(Application a) {
            return new ApplicationResponse(a.getId(), a.getProjectId(), a.getApplicationName(),
                    a.getApplicationCode(), a.getDescription(), a.getStatus(), a.getCreatedBy(), a.getCreatedDate(),
                    a.getUpdatedBy(), a.getUpdatedDate());
        }
    }

    /** A group an application is linked to. Groups are project level, so no customer is attached to it. */
    public record GroupLink(Long associationId, Long groupId, String groupName, String groupCode,
            RecordStatus status) {
    }

    public record ApplicationDetailResponse(ApplicationResponse application, List<GroupLink> groups) {
    }

    // ---- groups ---------------------------------------------------------------------------------------

    /** customerIds is optional: the business users (customers) to assign the new group to straight away. */
    public record CreateGroupRequest(
            @NotBlank @Size(max = 150) @Schema(example = "Web Support") String groupName,
            @NotBlank @Pattern(regexp = CODE_REGEX, message = CODE_MESSAGE) @Schema(example = "WEB") String groupCode,
            @Size(max = 1000) String description,
            @Size(max = 100) Set<@NotNull Long> customerIds) {
    }

    public record UpdateGroupRequest(
            @NotBlank @Size(max = 150) String groupName,
            @NotBlank @Pattern(regexp = CODE_REGEX, message = CODE_MESSAGE) String groupCode,
            @Size(max = 1000) String description) {
    }

    /** customerCount is the number of ACTIVE assigned business users; supportMemberCount is null without support view. */
    public record GroupResponse(Long id, Long projectId, String groupName, String groupCode, String description,
            RecordStatus status, long applicationCount, long customerCount, Long supportMemberCount,
            Instant createdDate, Instant updatedDate) {
    }

    public record AssignCustomersRequest(@NotEmpty @Size(max = 100) Set<@NotNull Long> customerIds) {
    }

    public record AssignGroupsRequest(@NotEmpty @Size(max = 100) Set<@NotNull Long> groupIds) {
    }

    /** A business user a group is assigned to. id is the assignment (link) id; the user fields are the business user. */
    public record GroupCustomerResponse(Long id, Long customerId, String customerName, Long userId, String username,
            String fullName, String contactEmail, RecordStatus status, Instant assignedDate) {
    }

    public record AddApplicationsRequest(@NotEmpty @Size(max = 100) Set<@NotNull Long> applicationIds) {
    }

    public record GroupApplicationResponse(Long associationId, Long groupId, Long applicationId,
            String applicationName, String applicationCode, RecordStatus applicationStatus, RecordStatus status,
            Instant createdDate) {
    }

    public record GroupDetailResponse(GroupResponse group, List<GroupApplicationResponse> applications,
            List<SupportMemberResponse> supportMembers) {
    }

    // ---- support team ---------------------------------------------------------------------------------

    public record SupportMemberInput(@NotNull Long userId,
            @Schema(description = "Defaults to SUPPORT_MEMBER") SupportRole supportRole) {
    }

    public record AddSupportMembersRequest(@NotEmpty @Size(max = 100) List<@NotNull @Valid SupportMemberInput> members) {
    }

    public record UpdateSupportMemberRequest(@NotNull SupportRole supportRole) {
    }

    public record SupportMemberResponse(Long id, Long groupId, Long userId, String username, String fullName,
            String email, boolean userActive, SupportRole supportRole, RecordStatus status, Long addedBy,
            Instant addedDate, Instant updatedDate) {
    }

    /** One group a support user belongs to. The group is shared by every assigned customer, so none is named here. */
    public record SupportAssignmentResponse(Long memberId, Long groupId, String groupName, String groupCode,
            RecordStatus groupStatus, SupportRole supportRole) {
    }

    // ---- customer detail --------------------------------------------------------------------------------


    public record CustomerCounts(long activeUsers, long applicationGroups, long activeApplicationGroups) {
    }

    /** user is the business user the customer stands for; users lists every link (more than one only for older data). */
    public record CustomerDetailResponse(CustomerResponse customer, CustomerUserResponse user,
            List<CustomerUserResponse> users,
            List<GroupDetailResponse> applicationGroups, CustomerCounts counts) {
    }
}
