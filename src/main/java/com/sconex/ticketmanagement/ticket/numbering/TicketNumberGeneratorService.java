package com.sconex.ticketmanagement.ticket.numbering;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.project.Project;
import lombok.RequiredArgsConstructor;

/** Generates T{SEQUENCE}-{PROJECT_CODE}-{YYYYMMDD}. The sequence is per project and never resets. */
@Service
@RequiredArgsConstructor
public class TicketNumberGeneratorService {

    private final TicketSequenceRepository sequences;
    private final TimeProvider time;

    @Transactional(propagation = Propagation.MANDATORY)
    public void initialise(Long projectId) {
        sequences.insert(projectId, time.now());
    }

    /** MANDATORY: reservation and ticket insert must share one transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public TicketNumber next(Project project) {
        long sequence = sequences.reserveNext(project.getId(), time.now());
        LocalDate date = time.today(project.getTimeZone());
        return new TicketNumber(sequence, format(sequence, project.getCode(), date));
    }

    static String format(long sequence, String projectCode, LocalDate date) {
        return "T" + sequence + "-" + projectCode + "-" + date.format(DateTimeFormatter.BASIC_ISO_DATE);
    }

    public record TicketNumber(long sequence, String value) {
    }
}
