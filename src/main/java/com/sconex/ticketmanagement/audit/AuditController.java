package com.sconex.ticketmanagement.audit;

import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.sconex.ticketmanagement.common.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class AuditController {

    private final AuditService service;

    // AuditLog is immutable and contains no sensitive columns, so it is its own read model.
    @GetMapping("/api/audit-logs")
    @Operation(summary = "View audit logs (permission AUDIT_VIEW)")
    public PageResponse<AuditLogView> list(Pageable pageable) {
        var page = service.list(pageable);
        return new PageResponse<>(page.content().stream().map(AuditLogView::of).toList(), page.page(), page.size(),
                page.totalElements(), page.totalPages());
    }
}
