package com.sconex.ticketmanagement.appgroup;

import java.time.Instant;

import com.sconex.ticketmanagement.common.RecordStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/**
 * A named grouping of applications with its own support team, owned by the project. It is assigned to any number
 * of business users through {@link CustomerApplicationGroup}.
 */
@Entity
@Table(name = "application_groups")
@Getter
@Setter
public class ApplicationGroup {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(updatable = false)
    private Long projectId;
    private String groupName;
    private String groupCode;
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
