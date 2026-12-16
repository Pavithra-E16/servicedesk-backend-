package com.sconex.ticketmanagement.appgroup;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.appgroup.AppGroupDtos.*;
import com.sconex.ticketmanagement.audit.AuditService;
import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.common.Pages;
import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.customer.CustomerAccess;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.ProjectContext;
import lombok.RequiredArgsConstructor;

/**
 * Project-scoped applications. An application may be linked to several groups (reuse is allowed), so it
 * is stored once; the links live in application_group_applications.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class ApplicationService {

    private final ApplicationRepository applications;
    private final GroupApplicationRepository links;
    private final ApplicationGroupRepository groups;
    private final CustomerApplicationGroupRepository assignments;
    private final CustomerAccess customerAccess;
    private final AccessService access;
    private final AuditService audit;
    private final TimeProvider time;

    public ApplicationResponse create(Long projectId, CreateApplicationRequest r) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_CREATE");
        String code = r.applicationCode().trim().toUpperCase(Locale.ROOT);
        if (applications.existsByProjectIdAndApplicationCodeIgnoreCase(projectId, code)) {
            throw new ApiException(ErrorCode.DUPLICATE_RESOURCE, "Application code already exists in this project");
        }
        Application a = new Application();
        a.setProjectId(projectId);
        a.setApplicationName(r.applicationName().trim());
        a.setApplicationCode(code);
        a.setDescription(blankToNull(r.description()));
        a.setStatus(RecordStatus.ACTIVE);
        a.setCreatedBy(ctx.userId());
        a.setCreatedDate(time.now());
        applications.saveAndFlush(a);
        audit.log("APPLICATION_CREATED", "APPLICATION", a.getId(), projectId, ctx.userId(),
                code + " " + a.getApplicationName());
        return ApplicationResponse.of(a);
    }

    public ApplicationResponse update(Long projectId, Long applicationId, UpdateApplicationRequest r) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_UPDATE");
        Application a = load(ctx, applicationId);
        String before = a.getApplicationName();
        a.setApplicationName(r.applicationName().trim());
        a.setDescription(blankToNull(r.description()));
        touch(a, ctx);
        applications.saveAndFlush(a);
        audit.log("APPLICATION_UPDATED", "APPLICATION", applicationId, projectId, ctx.userId(),
                before + " -> " + a.getApplicationName());
        return ApplicationResponse.of(a);
    }

    public ApplicationResponse setStatus(Long projectId, Long applicationId, RecordStatus status) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_UPDATE");
        Application a = load(ctx, applicationId);
        if (a.getStatus() != status) {
            a.setStatus(status);
            touch(a, ctx);
            applications.saveAndFlush(a);
            audit.log("APPLICATION_STATUS_CHANGED", "APPLICATION", applicationId, projectId, ctx.userId(),
                    status.name());
        }
        return ApplicationResponse.of(a);
    }

    @Transactional(readOnly = true)
    public ApplicationDetailResponse get(Long projectId, Long applicationId) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_VIEW");
        Application a = load(ctx, applicationId);
        var visible = customerAccess.visibility(ctx);
        List<GroupApplication> rows = links.findByApplicationIdAndProjectIdOrderById(applicationId, projectId);
        Map<Long, ApplicationGroup> groupById = groups
                .findByProjectIdAndIdIn(projectId, rows.stream().map(GroupApplication::getApplicationGroupId).toList())
                .stream().collect(Collectors.toMap(ApplicationGroup::getId, g -> g));
        Set<Long> visibleGroups = visibleGroupIds(ctx.projectId(), visible);
        List<GroupLink> groupLinks = rows.stream()
                .filter(l -> visibleGroups == null || visibleGroups.contains(l.getApplicationGroupId()))
                .map(l -> {
                    ApplicationGroup g = groupById.get(l.getApplicationGroupId());
                    return new GroupLink(l.getId(), g.getId(), g.getGroupName(), g.getGroupCode(), l.getStatus());
                }).toList();
        return new ApplicationDetailResponse(ApplicationResponse.of(a), groupLinks);
    }

    @Transactional(readOnly = true)
    public PageResponse<ApplicationResponse> search(Long projectId, String q, RecordStatus status, Long groupId,
            Pageable pageable) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_VIEW");
        var visible = customerAccess.visibility(ctx);
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
        return PageResponse.of(applications.search(projectId, like, status, groupId, visible.restricted(),
                visible.queryIds(), RecordStatus.ACTIVE,
                Pages.safe(pageable, Sort.by("applicationName"), "id", "applicationName", "applicationCode",
                        "status", "createdDate")).map(ApplicationResponse::of));
    }

    private Application load(ProjectContext ctx, Long applicationId) {
        Application a = applications.findByIdAndProjectId(applicationId, ctx.projectId())
                .orElseThrow(() -> ApiException.notFound("Application"));
        if (customerAccess.visibility(ctx).restricted() && !visibleToRestricted(ctx, applicationId)) {
            throw ApiException.notFound("Application");
        }
        return a;
    }

    private boolean visibleToRestricted(ProjectContext ctx, Long applicationId) {
        Set<Long> visibleGroups = visibleGroupIds(ctx.projectId(), customerAccess.visibility(ctx));
        return links.findByApplicationIdAndProjectIdOrderById(applicationId, ctx.projectId()).stream()
                .filter(l -> l.getStatus() == RecordStatus.ACTIVE)
                .anyMatch(l -> visibleGroups == null || visibleGroups.contains(l.getApplicationGroupId()));
    }

    /** The groups actively assigned to the customers the caller may see; null when the caller sees every group. */
    private Set<Long> visibleGroupIds(Long projectId, CustomerAccess.Visibility visible) {
        return visible.restricted()
                ? new HashSet<>(assignments.activeGroupIdsOfCustomers(projectId, visible.queryIds(),
                        RecordStatus.ACTIVE))
                : null;
    }

    private void touch(Application a, ProjectContext ctx) {
        a.setUpdatedBy(ctx.userId());
        a.setUpdatedDate(time.now());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
