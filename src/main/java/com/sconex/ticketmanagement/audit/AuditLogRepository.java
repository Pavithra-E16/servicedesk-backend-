package com.sconex.ticketmanagement.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/** Deliberately exposes no update or delete operations. */
public interface AuditLogRepository extends Repository<AuditLog, Long> {
    AuditLog save(AuditLog log);

    Page<AuditLog> findAll(Pageable pageable);
}
