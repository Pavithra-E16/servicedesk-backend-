package com.sconex.ticketmanagement.project;

import java.time.ZoneId;
import java.util.Locale;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.audit.AuditService;
import com.sconex.ticketmanagement.common.DeletionGuard;
import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.common.Pages;
import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.project.ProjectDtos.*;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.CurrentUser;
import com.sconex.ticketmanagement.ticket.numbering.TicketNumberGeneratorService;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class ProjectService {

    private final ProjectRepository projects;
    private final TicketNumberGeneratorService numbering;
    private final AccessService access;
    private final CurrentUser currentUser;
    private final AuditService audit;
    private final TimeProvider time;
    private final DeletionGuard guard;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    @PreAuthorize("@access.global('PROJECT_MANAGE')")
    public ProjectResponse create(CreateProjectRequest r) {
        if (projects.existsByCodeIgnoreCase(r.code()) || projects.existsByNameIgnoreCase(r.name())) {
            throw new ApiException(ErrorCode.DUPLICATE_RESOURCE, "Project name or code already exists");
        }
        Project p = new Project();
        p.setName(r.name().trim());
        p.setCode(r.code());
        p.setDescription(r.description());
        p.setTimeZone(validZone(r.timeZone()));
        p.setAllowOvernightWorklogs(Boolean.TRUE.equals(r.allowOvernightWorklogs()));
        p.setStatus(ProjectStatus.ACTIVE);
        p.setCreatedBy(currentUser.id());
        p.setCreatedDate(time.now());
        projects.saveAndFlush(p);
        numbering.initialise(p.getId());
        audit.log("PROJECT_CREATED", "PROJECT", p.getId(), p.getId(), currentUser.id(), p.getCode());
        return ProjectResponse.of(p);
    }

    /** Allowed for a global project manager, or for a project member holding PROJECT_CONFIGURE. */
    public ProjectResponse update(Long id, UpdateProjectRequest r) {
        Project p = access.global("PROJECT_MANAGE") ? find(id) : access.require(id, "PROJECT_CONFIGURE").project();
        if (projects.existsByNameIgnoreCaseAndIdNot(r.name(), id)) {
            throw new ApiException(ErrorCode.DUPLICATE_RESOURCE, "Project name already exists");
        }
        p.setName(r.name().trim());
        p.setDescription(r.description());
        p.setTimeZone(validZone(r.timeZone()));
        p.setAllowOvernightWorklogs(r.allowOvernightWorklogs());
        touch(p);
        projects.save(p);
        audit.log("PROJECT_UPDATED", "PROJECT", id, id, currentUser.id(), p.getName());
        return ProjectResponse.of(p);
    }

    @PreAuthorize("@access.global('PROJECT_MANAGE')")
    public ProjectResponse setStatus(Long id, ProjectStatus status) {
        Project p = find(id);
        p.setStatus(status);
        touch(p);
        audit.log("PROJECT_STATUS_CHANGED", "PROJECT", id, id, currentUser.id(), status.name());
        return ProjectResponse.of(p);
    }

    /** Deletes a project that holds no tickets, members or notifications; otherwise deactivate it instead. */
    @PreAuthorize("@access.global('PROJECT_MANAGE')")
    public void delete(Long id) {
        DeletionGuard.requireValidId(id);
        Project p = find(id);
        guard.requireNoDependents("Project", id, java.util.List.of(
                DeletionGuard.ref("tickets", "select count(*) from tickets where project_id = ?"),
                DeletionGuard.ref("members/role assignments",
                        "select count(*) from project_user_roles where project_id = ?"),
                DeletionGuard.ref("notifications", "select count(*) from notifications where project_id = ?")));
        jdbc.update("delete from project_ticket_sequence where project_id = ?", id);
        projects.delete(p);
        projects.flush();
        audit.log("PROJECT_DELETED", "PROJECT", id, null, currentUser.id(), p.getCode());
    }

    @Transactional(readOnly = true)
    public ProjectResponse get(Long id) {
        return ProjectResponse.of(access.global("PROJECT_MANAGE") ? find(id) : access.context(id).project());
    }

    @Transactional(readOnly = true)
    public PageResponse<ProjectResponse> search(String q, ProjectStatus status, Pageable pageable) {
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
        boolean all = access.global("PROJECT_VIEW");
        ProjectStatus filter = all ? status : ProjectStatus.ACTIVE;
        return PageResponse.of(projects
                .search(like, filter, all, currentUser.id(),
                        Pages.safe(pageable, Sort.by("id"), "id", "name", "code", "createdDate"))
                .map(ProjectResponse::of));
    }

    private String validZone(String zone) {
        if (!ZoneId.getAvailableZoneIds().contains(zone)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Unknown time zone: " + zone);
        }
        return zone;
    }

    private void touch(Project p) {
        p.setUpdatedBy(currentUser.id());
        p.setUpdatedDate(time.now());
    }

    private Project find(Long id) {
        return projects.findById(id).orElseThrow(() -> ApiException.notFound("Project"));
    }
}
