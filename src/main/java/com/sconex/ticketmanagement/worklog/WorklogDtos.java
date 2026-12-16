package com.sconex.ticketmanagement.worklog;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.user.UserDirectory.UserRef;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class WorklogDtos {

    private WorklogDtos() {
    }

    /** Total hours is intentionally not accepted from clients. */
    public record WorklogRequest(@NotNull LocalDate workDate,
            @NotNull @Schema(type = "string", example = "09:30") LocalTime startTime,
            @NotNull @Schema(type = "string", example = "12:00") LocalTime endTime,
            @NotBlank @Size(max = 2000) String description) {
    }

    public record WorklogResponse(Long id, Long ticketId, Long projectId, UserRef developer, LocalDate workDate,
            LocalTime startTime, LocalTime endTime, BigDecimal totalHours, String description, Instant createdDate,
            Instant updatedDate) {
    }

    public record WorklogPage(BigDecimal totalHours, PageResponse<WorklogResponse> worklogs) {
    }
}
