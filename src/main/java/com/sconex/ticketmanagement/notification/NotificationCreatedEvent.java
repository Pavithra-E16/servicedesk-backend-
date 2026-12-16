package com.sconex.ticketmanagement.notification;

/**
 * Published for each in-app notification. A future channel (e-mail, chat) only needs a
 * {@code @TransactionalEventListener} for this event; no business code changes.
 */
public record NotificationCreatedEvent(Long userId, Long projectId, Long ticketId, NotificationType type,
        String message) {
}
