package com.sconex.ticketmanagement.ticket.history;

import java.time.Instant;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "ticket_history")
@Getter
@Setter
public class TicketHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long ticketId;
    private Long projectId;
    private String actionType;
    private String oldValue;
    private String newValue;
    private String comments;
    private Long changedBy;
    private Instant changedDate;
}
