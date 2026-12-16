package com.sconex.ticketmanagement.worklog;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "worklogs")
@Getter
@Setter
public class Worklog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long ticketId;
    private Long projectId;
    private Long developerId;
    private LocalDate workDate;
    private LocalTime startTime;
    private LocalTime endTime;
    private BigDecimal totalHours;
    private String description;
    private boolean deleted;
    private Instant createdDate;
    private Instant updatedDate;
    @Version
    private Long version;
}
