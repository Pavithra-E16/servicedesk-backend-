package com.sconex.ticketmanagement.ticket.numbering;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.project.Project;

@ExtendWith(MockitoExtension.class)
class TicketNumberGeneratorServiceTest {

    @Mock
    TicketSequenceRepository repository;

    @Test
    void usesProjectTimeZoneForTheDate() {
        var time = new TimeProvider(Clock.fixed(Instant.parse("2026-12-08T20:00:00Z"), ZoneOffset.UTC));
        var service = new TicketNumberGeneratorService(repository, time);
        Project project = new Project();
        project.setId(7L);
        project.setCode("ORGI");
        project.setTimeZone("Asia/Kolkata");
        when(repository.reserveNext(eq(7L), any())).thenReturn(4L);

        assertEquals("T4-ORGI-20261209", service.next(project).value());
    }
}
