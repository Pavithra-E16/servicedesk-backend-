package com.sconex.ticketmanagement.audit;

import java.time.Instant;

public record AuditLogView(Long id, String action, String entityType, Long entityId, Long projectId, Long actorId,
        String details, Instant createdDate) {

    static AuditLogView of(AuditLog a) {
        return new AuditLogView(a.getId(), a.getAction(), a.getEntityType(), a.getEntityId(), a.getProjectId(),
                a.getActorId(), a.getDetails(), a.getCreatedDate());
    }
}
