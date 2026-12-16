package com.sconex.ticketmanagement.ticket.common;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;

/** Query-string filters shared by ticket lists, dashboards and reports. Dates are in the project time zone. */
public record TicketFilter(
        TicketType type,
        TicketStatus status,
        Priority priority,
        Long developerId,
        Boolean unassigned,
        String q,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdFrom,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdTo,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate resolvedFrom,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate resolvedTo) {

    public TicketFilter withType(TicketType forced) {
        return new TicketFilter(forced, status, priority, developerId, unassigned, q, createdFrom, createdTo,
                resolvedFrom, resolvedTo);
    }

    public static TicketFilter none() {
        return new TicketFilter(null, null, null, null, null, null, null, null, null, null);
    }
}
