package com.sconex.ticketmanagement.ticket.numbering;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import lombok.RequiredArgsConstructor;

@Repository
@RequiredArgsConstructor
public class TicketSequenceRepository {

    private final JdbcTemplate jdbc;

    public void insert(Long projectId, Instant now) {
        jdbc.update("insert into project_ticket_sequence (project_id, last_sequence, updated_date) values (?, 0, ?)",
                projectId, utc(now));
    }

    /**
     * Atomically reserves the next value. The UPDATE takes an exclusive row lock that is held until the
     * surrounding transaction ends, so concurrent callers queue behind it and the following read returns
     * exactly the value written here. A rollback releases the number again.
     */
    public long reserveNext(Long projectId, Instant now) {
        int rows = jdbc.update("update project_ticket_sequence set last_sequence = last_sequence + 1, "
                + "updated_date = ? where project_id = ?", utc(now), projectId);
        if (rows != 1) {
            throw new IllegalStateException("No ticket sequence row for project " + projectId);
        }
        return jdbc.queryForObject("select last_sequence from project_ticket_sequence where project_id = ?",
                Long.class, projectId);
    }

    private static LocalDateTime utc(Instant i) {
        return LocalDateTime.ofInstant(i, ZoneOffset.UTC);
    }
}
