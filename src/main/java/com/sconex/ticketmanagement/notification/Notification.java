package com.sconex.ticketmanagement.notification;

import java.time.Instant;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "notifications")
@Getter
@Setter
public class Notification {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long userId;
    private Long projectId;
    private Long ticketId;
    @Enumerated(EnumType.STRING)
    private NotificationType notificationType;
    private String message;
    @Column(name = "is_read")
    private boolean read;
    private Instant createdDate;
    private Instant readDate;
}
