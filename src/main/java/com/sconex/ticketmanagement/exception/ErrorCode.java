package com.sconex.ticketmanagement.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED),
    INVALID_TOKEN(HttpStatus.UNAUTHORIZED),
    ACCESS_DENIED(HttpStatus.FORBIDDEN),
    PROJECT_ACCESS_DENIED(HttpStatus.FORBIDDEN),
    PROJECT_INACTIVE(HttpStatus.FORBIDDEN),
    NOT_FOUND(HttpStatus.NOT_FOUND),
    DUPLICATE_RESOURCE(HttpStatus.CONFLICT),
    DUPLICATE_TICKET_NUMBER(HttpStatus.CONFLICT),
    INVALID_MEMBERSHIP(HttpStatus.UNPROCESSABLE_CONTENT),
    INACTIVE_RESOURCE(HttpStatus.CONFLICT),
    INVALID_TRANSITION(HttpStatus.CONFLICT),
    REOPEN_WINDOW_EXPIRED(HttpStatus.CONFLICT),
    INVALID_WORKLOG(HttpStatus.UNPROCESSABLE_CONTENT),
    INVALID_ATTACHMENT(HttpStatus.UNPROCESSABLE_CONTENT),
    CONSTRAINT_VIOLATION(HttpStatus.CONFLICT),
    CONCURRENT_MODIFICATION(HttpStatus.CONFLICT),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR);

    private final HttpStatus status;

    ErrorCode(HttpStatus status) {
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
