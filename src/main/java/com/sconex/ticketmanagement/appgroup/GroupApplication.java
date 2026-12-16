package com.sconex.ticketmanagement.appgroup;

import java.time.Instant;

import com.sconex.ticketmanagement.common.RecordStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "application_group_applications")
@Getter
@Setter
public class GroupApplication {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(updatable = false)
    private Long projectId;
    @Column(updatable = false)
    private Long applicationGroupId;
    @Column(updatable = false)
    private Long applicationId;
    @Enumerated(EnumType.STRING)
    private RecordStatus status;
    @Column(updatable = false)
    private Long createdBy;
    @Column(updatable = false)
    private Instant createdDate;
    private Long updatedBy;
    private Instant updatedDate;
}
