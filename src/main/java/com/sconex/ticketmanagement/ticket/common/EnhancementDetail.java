package com.sconex.ticketmanagement.ticket.common;

import java.time.LocalDate;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "enhancement_details")
@Getter
@Setter
public class EnhancementDetail {
    @Id
    private Long ticketId;
    private LocalDate enhancementDate;
}
