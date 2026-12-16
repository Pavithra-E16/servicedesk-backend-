package com.sconex.ticketmanagement.appgroup;

import java.time.Instant;

import com.sconex.ticketmanagement.common.RecordStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** A project-scoped application. It may be used by several groups; it is never duplicated per group. */
@Entity
@Table(name = "applications")
@Getter
@Setter
public class Application {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(updatable = false)
    private Long projectId;
    private String applicationName;
    @Column(updatable = false)
    private String applicationCode;
    private String description;
    @Enumerated(EnumType.STRING)
    private RecordStatus status;
    @Column(updatable = false)
    private Long createdBy;
    @Column(updatable = false)
    private Instant createdDate;
    private Long updatedBy;
    private Instant updatedDate;
}
