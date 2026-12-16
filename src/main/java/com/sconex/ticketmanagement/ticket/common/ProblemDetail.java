package com.sconex.ticketmanagement.ticket.common;

import java.time.LocalDate;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "problem_details")
@Getter
@Setter
public class ProblemDetail {
    @Id
    private Long ticketId;
    private Long projectId;
    private LocalDate problemDate;
    private Integer usersImpacted;
    private Long incidentTicketId;
    private String classification;
}
