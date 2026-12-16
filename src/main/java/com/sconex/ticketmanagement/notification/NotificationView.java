package com.sconex.ticketmanagement.notification;

import java.time.Instant;

public record NotificationView(Long id, Long projectId, Long ticketId, NotificationType type, String message,
        boolean read, Instant createdDate, Instant readDate) {

    static NotificationView of(Notification n) {
        return new NotificationView(n.getId(), n.getProjectId(), n.getTicketId(), n.getNotificationType(),
                n.getMessage(), n.isRead(), n.getCreatedDate(), n.getReadDate());
    }
}
