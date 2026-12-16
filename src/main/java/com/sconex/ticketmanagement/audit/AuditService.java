package com.sconex.ticketmanagement.audit;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.common.Pages;
import com.sconex.ticketmanagement.common.TimeProvider;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogRepository repository;
    private final TimeProvider time;

    @Transactional
    public void log(String action, String entityType, Long entityId, Long projectId, Long actorId, String details) {
        String text = details != null && details.length() > 2000 ? details.substring(0, 2000) : details;
        repository.save(new AuditLog(null, action, entityType, entityId, projectId, actorId, text, time.now()));
    }

    @PreAuthorize("@access.global('AUDIT_VIEW')")
    @Transactional(readOnly = true)
    public PageResponse<AuditLog> list(Pageable pageable) {
        return PageResponse.of(repository.findAll(
                Pages.safe(pageable, Sort.by(Sort.Direction.DESC, "id"), "id", "createdDate", "action")));
    }
}
