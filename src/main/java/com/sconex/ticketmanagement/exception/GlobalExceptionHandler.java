package com.sconex.ticketmanagement.exception;

import java.util.List;
import java.util.Locale;

import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ErrorResponse> api(ApiException e, HttpServletRequest req) {
        return build(e.code(), e.getMessage(), List.of(), req);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorResponse> invalid(MethodArgumentNotValidException e, HttpServletRequest req) {
        var details = e.getBindingResult().getFieldErrors().stream()
                .map(f -> new ErrorResponse.FieldIssue(f.getField(), f.getDefaultMessage())).toList();
        return build(ErrorCode.VALIDATION_FAILED, "Request validation failed", details, req);
    }

    @ExceptionHandler({ HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            HandlerMethodValidationException.class })
    ResponseEntity<ErrorResponse> malformed(Exception e, HttpServletRequest req) {
        return build(ErrorCode.VALIDATION_FAILED, "Malformed request or invalid parameter value", List.of(), req);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ErrorResponse> tooLarge(MaxUploadSizeExceededException e, HttpServletRequest req) {
        return build(ErrorCode.INVALID_ATTACHMENT, "File exceeds the maximum allowed size", List.of(), req);
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ErrorResponse> denied(AccessDeniedException e, HttpServletRequest req) {
        return build(ErrorCode.ACCESS_DENIED, "You do not have permission to perform this action", List.of(), req);
    }

    @ExceptionHandler(ConcurrencyFailureException.class)
    ResponseEntity<ErrorResponse> concurrency(ConcurrencyFailureException e, HttpServletRequest req) {
        return build(ErrorCode.CONCURRENT_MODIFICATION,
                "The record was changed by another request. Reload and try again.", List.of(), req);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ErrorResponse> integrity(DataIntegrityViolationException e, HttpServletRequest req) {
        String cause = String.valueOf(e.getMostSpecificCause().getMessage()).toLowerCase(Locale.ROOT);
        log.warn("Constraint violation on {}: {}", req.getRequestURI(), cause);
        if (cause.contains("uq_tickets_number") || cause.contains("uq_tickets_project_seq")) {
            return build(ErrorCode.DUPLICATE_TICKET_NUMBER, "Duplicate ticket number", List.of(), req);
        }
        if (cause.contains("uq_agsm_one_active_lead")) {
            return build(ErrorCode.DUPLICATE_RESOURCE, "The group already has an active support lead", List.of(), req);
        }
        if (cause.contains("uq_bc_") || cause.contains("uq_bcu_") || cause.contains("uq_app_")
                || cause.contains("uq_ag_") || cause.contains("uq_aga_") || cause.contains("uq_agsm_")) {
            return build(ErrorCode.DUPLICATE_RESOURCE,
                    "A record with the same unique value or association already exists", List.of(), req);
        }
        return build(ErrorCode.CONSTRAINT_VIOLATION, "The request conflicts with existing data", List.of(), req);
    }

    /** The client closed the connection (page refresh, closed tab). Nothing can be sent back. */
    @ExceptionHandler(org.apache.catalina.connector.ClientAbortException.class)
    void clientAborted(HttpServletRequest req) {
        log.debug("Client aborted the connection on {}", req.getRequestURI());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<?> unexpected(Exception e, HttpServletRequest req) {
        // Spring MVC's own errors (404, 405, 415 ...) keep their status.
        if (e instanceof org.springframework.web.ErrorResponse spring) {
            return ResponseEntity.status(spring.getStatusCode()).body(new ErrorResponse(java.time.Instant.now(),
                    spring.getStatusCode().value(), "REQUEST_ERROR", spring.getBody().getDetail(), List.of(),
                    req.getRequestURI()));
        }
        log.error("Unhandled error on {}", req.getRequestURI(), e);
        return build(ErrorCode.INTERNAL_ERROR, "An unexpected error occurred", List.of(), req);
    }

    private ResponseEntity<ErrorResponse> build(ErrorCode code, String message,
            List<ErrorResponse.FieldIssue> details, HttpServletRequest req) {
        return ResponseEntity.status(code.status())
                .body(ErrorResponse.of(code, message, details, req.getRequestURI()));
    }
}
