package com.sconex.ticketmanagement.ticket.common;

import java.time.LocalDate;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "incident_details")
@Getter
@Setter
public class IncidentDetail {
    @Id
    private Long ticketId;
    private LocalDate incidentDate;
    private Integer usersImpacted;
    @Enumerated(EnumType.STRING)
    private Priority priority;
}
