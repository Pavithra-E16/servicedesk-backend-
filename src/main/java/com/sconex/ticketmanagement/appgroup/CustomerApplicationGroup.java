package com.sconex.ticketmanagement.appgroup;

import java.time.Instant;

import com.sconex.ticketmanagement.common.RecordStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/**
 * The assignment of one project-level application group to one business user's customer. One row per pair:
 * unassigning sets INACTIVE and assigning again reactivates the same row.
 */
@Entity
@Table(name = "customer_application_groups")
@Getter
@Setter
public class CustomerApplicationGroup {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(updatable = false)
    private Long projectId;
    @Column(updatable = false)
    private Long customerId;
    @Column(updatable = false)
    private Long applicationGroupId;
    @Enumerated(EnumType.STRING)
    private RecordStatus status;
    @Column(updatable = false)
    private Long createdBy;
    @Column(updatable = false)
    private Instant createdDate;
    private Long updatedBy;
    private Instant updatedDate;
}
