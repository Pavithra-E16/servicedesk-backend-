package com.sconex.ticketmanagement.common;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

/** Single source of server time (UTC, millisecond precision). */
@Component
@RequiredArgsConstructor
public class TimeProvider {

    private final Clock clock;

    public Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }

    public LocalDate today(String zone) {
        return now().atZone(ZoneId.of(zone)).toLocalDate();
    }
}
