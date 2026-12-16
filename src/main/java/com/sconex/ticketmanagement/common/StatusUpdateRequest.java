package com.sconex.ticketmanagement.common;

import jakarta.validation.constraints.NotNull;

public record StatusUpdateRequest(@NotNull RecordStatus status) {
}
