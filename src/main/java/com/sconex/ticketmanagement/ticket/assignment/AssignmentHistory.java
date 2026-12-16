package com.sconex.ticketmanagement.ticket.assignment;

import java.time.Instant;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "ticket_assignment_history")
@Getter
@Setter
public class AssignmentHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long ticketId;
    private Long projectId;
    private Long previousAssignee;
    private Long newAssignee;
    private Long assignedBy;
    private Instant assignedDate;
    private String comments;
}
