package com.sconex.ticketmanagement.ticket.workflow;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.ticket.common.TicketRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** Safe to run on several instances at once: each close is a conditional update. */
@Slf4j
@Service
@RequiredArgsConstructor
public class AutoCloseService {

    private static final int BATCH = 200;

    private final TicketRepository tickets;
    private final TicketCloser closer;
    private final TimeProvider time;

    public int closeDueTickets() {
        Instant now = time.now();
        int closed = 0;
        List<Long> due;
        do {
            due = tickets.findDueForClose(now, PageRequest.of(0, BATCH));
            int before = closed;
            for (Long id : due) {
                try {
                    if (closer.close(id, now)) {
                        closed++;
                    }
                } catch (RuntimeException e) {
                    log.error("Auto-close failed for ticket {}", id, e);
                }
            }
            if (closed == before) {
                break;
            }
        } while (due.size() == BATCH);
        if (closed > 0) {
            log.info("Auto-closed {} ticket(s)", closed);
        }
        return closed;
    }
}
