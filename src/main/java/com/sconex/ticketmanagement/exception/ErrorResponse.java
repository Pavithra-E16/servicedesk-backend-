package com.sconex.ticketmanagement.exception;

import java.time.Instant;
import java.util.List;

public record ErrorResponse(Instant timestamp, int status, String errorCode, String message,
        List<FieldIssue> details, String path) {

    public record FieldIssue(String field, String message) {
    }

    public static ErrorResponse of(ErrorCode code, String message, List<FieldIssue> details, String path) {
        return new ErrorResponse(Instant.now(), code.status().value(), code.name(), message, details, path);
    }
}
