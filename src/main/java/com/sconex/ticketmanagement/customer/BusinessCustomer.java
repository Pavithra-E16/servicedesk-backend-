package com.sconex.ticketmanagement.customer;

import java.time.Instant;

import com.sconex.ticketmanagement.common.RecordStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** A customer organization (for example "ABC Company"). Not a login account. */
@Entity
@Table(name = "business_customers")
@Getter
@Setter
public class BusinessCustomer {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(updatable = false)
    private Long projectId;
    private String customerName;
    @Column(updatable = false)
    private String customerCode;
    private String description;
    private String contactEmail;
    /** The linked user's username (read-only), so lists can search and sort by it. */
    @org.hibernate.annotations.Formula("(select min(u.username) from business_customer_users cu"
            + " join users u on u.id = cu.user_id where cu.customer_id = id)")
    private String username;
    private String contactPhone;
    private String address;
    @Enumerated(EnumType.STRING)
    private RecordStatus status;
    @Column(updatable = false)
    private Long createdBy;
    @Column(updatable = false)
    private Instant createdDate;
    private Long updatedBy;
    private Instant updatedDate;
}
