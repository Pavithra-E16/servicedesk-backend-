package com.sconex.ticketmanagement.customer;

import java.time.Instant;

import com.sconex.ticketmanagement.common.RecordStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** Links an existing Phase 1 user to a customer. It never owns credentials. */
@Entity
@Table(name = "business_customer_users")
@Getter
@Setter
public class CustomerUser {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(updatable = false)
    private Long projectId;
    @Column(updatable = false)
    private Long customerId;
    @Column(updatable = false)
    private Long userId;
    private String customerUserType;
    @Column(name = "is_primary")
    private boolean primary;
    @Enumerated(EnumType.STRING)
    private RecordStatus status;
    @Column(updatable = false)
    private Long createdBy;
    @Column(updatable = false)
    private Instant createdDate;
    private Long updatedBy;
    private Instant updatedDate;
}
