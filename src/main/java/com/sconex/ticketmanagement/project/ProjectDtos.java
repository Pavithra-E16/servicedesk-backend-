package com.sconex.ticketmanagement.project;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class ProjectDtos {

    private ProjectDtos() {
    }

    public record CreateProjectRequest(
            @NotBlank @Size(max = 150) @Schema(example = "ORGI Platform") String name,
            @NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9]{1,19}$", message = "2-20 upper-case letters or digits")
            @Schema(example = "ORGI") String code,
            @Size(max = 1000) String description,
            @NotBlank @Schema(example = "Asia/Kolkata") String timeZone,
            Boolean allowOvernightWorklogs) {
    }

    /** The project code is deliberately absent: it is immutable. */
    public record UpdateProjectRequest(@NotBlank @Size(max = 150) String name, @Size(max = 1000) String description,
            @NotBlank String timeZone, @NotNull Boolean allowOvernightWorklogs) {
    }

    public record ProjectStatusRequest(@NotNull ProjectStatus status) {
    }

    public record ProjectResponse(Long id, String name, String code, String description, ProjectStatus status,
            String timeZone, boolean allowOvernightWorklogs, Long createdBy, Instant createdDate, Long updatedBy,
            Instant updatedDate) {

        static ProjectResponse of(Project p) {
            return new ProjectResponse(p.getId(), p.getName(), p.getCode(), p.getDescription(), p.getStatus(),
                    p.getTimeZone(), p.isAllowOvernightWorklogs(), p.getCreatedBy(), p.getCreatedDate(),
                    p.getUpdatedBy(), p.getUpdatedDate());
        }
    }
}
