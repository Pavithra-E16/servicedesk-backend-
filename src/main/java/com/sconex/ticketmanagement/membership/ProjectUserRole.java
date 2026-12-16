package com.sconex.ticketmanagement.membership;

import java.time.Instant;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** A role held by a user. A null projectId means a global role. */
@Entity
@Table(name = "project_user_roles")
@Getter
@Setter
public class ProjectUserRole {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long projectId;
    private Long userId;
    private Long roleId;
    private Long assignedBy;
    private Instant assignedDate;
    @Enumerated(EnumType.STRING)
    private AssignmentStatus status;
}
