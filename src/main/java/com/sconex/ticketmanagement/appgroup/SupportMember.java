package com.sconex.ticketmanagement.appgroup;

import java.time.Instant;

import com.sconex.ticketmanagement.common.RecordStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** One internal user on one group's support team. Teams of different groups are fully independent. */
@Entity
@Table(name = "application_group_support_members")
@Getter
@Setter
public class SupportMember {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(updatable = false)
    private Long projectId;
    @Column(updatable = false)
    private Long applicationGroupId;
    @Column(updatable = false)
    private Long supportUserId;
    @Enumerated(EnumType.STRING)
    private SupportRole supportRole;
    @Enumerated(EnumType.STRING)
    private RecordStatus status;
    @Column(updatable = false)
    private Long addedBy;
    private Instant addedDate;
    private Long updatedBy;
    private Instant updatedDate;
}
