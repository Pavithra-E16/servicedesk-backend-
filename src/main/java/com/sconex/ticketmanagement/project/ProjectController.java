package com.sconex.ticketmanagement.project;

import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.project.ProjectDtos.*;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/projects")
@RequiredArgsConstructor
public class ProjectController {

    private final ProjectService service;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create project (global PROJECT_MANAGE)")
    public ProjectResponse create(@Valid @RequestBody CreateProjectRequest request) {
        return service.create(request);
    }

    @GetMapping
    @Operation(summary = "List projects visible to the caller")
    public PageResponse<ProjectResponse> search(@RequestParam(required = false) String q,
            @RequestParam(required = false) ProjectStatus status, Pageable pageable) {
        return service.search(q, status, pageable);
    }

    @GetMapping("/{projectId}")
    public ProjectResponse get(@PathVariable Long projectId) {
        return service.get(projectId);
    }

    @PutMapping("/{projectId}")
    @Operation(summary = "Update project (PROJECT_MANAGE or PROJECT_CONFIGURE). The code cannot change.")
    public ProjectResponse update(@PathVariable Long projectId, @Valid @RequestBody UpdateProjectRequest request) {
        return service.update(projectId, request);
    }

    @DeleteMapping("/{projectId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete an empty project (global PROJECT_MANAGE); 409 if tickets or members exist")
    public void delete(@PathVariable Long projectId) {
        service.delete(projectId);
    }

    @PatchMapping("/{projectId}/status")
    @Operation(summary = "Activate or deactivate (global PROJECT_MANAGE)")
    public ProjectResponse status(@PathVariable Long projectId, @Valid @RequestBody ProjectStatusRequest request) {
        return service.setStatus(projectId, request.status());
    }
}
