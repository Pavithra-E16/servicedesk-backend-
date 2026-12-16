package com.sconex.ticketmanagement.project;

import java.time.Instant;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "projects")
@Getter
@Setter
public class Project {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    @Column(updatable = false)
    private String code;
    private String description;
    @Enumerated(EnumType.STRING)
    private ProjectStatus status;
    private String timeZone;
    private boolean allowOvernightWorklogs;
    private Long createdBy;
    private Instant createdDate;
    private Long updatedBy;
    private Instant updatedDate;
}
