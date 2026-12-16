package com.sconex.ticketmanagement;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.report.Table;
import com.sconex.ticketmanagement.report.TableExporter;
import com.sconex.ticketmanagement.ticket.common.TicketStatus;
import com.sconex.ticketmanagement.ticket.workflow.TicketWorkflow;
import com.sconex.ticketmanagement.worklog.WorklogCalculator;

class UnitRulesTest {

    @ParameterizedTest
    @CsvSource({ "09:00,12:30,false,3.50", "09:00,09:20,false,0.33", "22:00,02:00,true,4.00" })
    void worklogHours(LocalTime start, LocalTime end, boolean overnight, BigDecimal expected) {
        assertEquals(expected, WorklogCalculator.hours(start, end, overnight));
    }

    @Test
    void invalidWorklogDurations() {
        assertThrows(ApiException.class,
                () -> WorklogCalculator.hours(LocalTime.of(22, 0), LocalTime.of(2, 0), false));
        assertThrows(ApiException.class,
                () -> WorklogCalculator.hours(LocalTime.of(9, 0), LocalTime.of(9, 0), true));
    }

    @Test
    void reopenOnlyStrictlyBeforeDeadline() {
        Instant deadline = Instant.parse("2026-12-09T10:00:00Z");
        assertTrue(TicketWorkflow.canReopen(TicketStatus.RESOLVED, deadline, deadline.minusMillis(1)));
        assertFalse(TicketWorkflow.canReopen(TicketStatus.RESOLVED, deadline, deadline));
        assertFalse(TicketWorkflow.canReopen(TicketStatus.RESOLVED, deadline, deadline.plusMillis(1)));
        assertFalse(TicketWorkflow.canReopen(TicketStatus.CLOSED, deadline, deadline.minusSeconds(60)));
    }

    @Test
    void workflowRejectsShortcuts() {
        TicketWorkflow.requireTransition(TicketStatus.IN_PROGRESS, TicketStatus.RESOLVED);
        assertThrows(ApiException.class,
                () -> TicketWorkflow.requireTransition(TicketStatus.NEW, TicketStatus.RESOLVED));
        assertThrows(ApiException.class,
                () -> TicketWorkflow.requireTransition(TicketStatus.CLOSED, TicketStatus.IN_PROGRESS));
    }

    @Test
    void csvNeutralisesFormulas() {
        String csv = new String(new TableExporter()
                .csv(new Table("t", List.of("a"), List.of(List.<Object>of("=1+1")))));
        assertTrue(csv.contains("\"'=1+1\""));
    }
}
