package com.sconex.ticketmanagement.ticket.common;

import java.time.Instant;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "tickets")
@Getter
@Setter
public class Ticket {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(updatable = false)
    private String ticketNumber;
    @Column(updatable = false)
    private Long projectId;
    @Column(updatable = false)
    private Long sequenceNumber;
    @Enumerated(EnumType.STRING)
    @Column(updatable = false)
    private TicketType ticketType;
    private String summary;
    private String description;
    @Enumerated(EnumType.STRING)
    private TicketStatus status;
    private Long assignedTo;
    @Column(updatable = false)
    private Long createdBy;
    @Column(updatable = false)
    private Instant createdDate;
    private Long updatedBy;
    private Instant updatedDate;
    private Long resolvedBy;
    private Instant resolvedDate;
    private Instant autoCloseDate;
    private Instant closedDate;
    private Long reopenedBy;
    private Instant reopenedDate;
    private String reopenReason;
    /** Optional Phase 2 classification; all null for tickets that do not use it. */
    private Long customerId;
    private Long applicationGroupId;
    private Long applicationId;
    private Long customerUserId;
    @Column(name = "is_deleted")
    private boolean deleted;
    @Version
    private Long version;
}
