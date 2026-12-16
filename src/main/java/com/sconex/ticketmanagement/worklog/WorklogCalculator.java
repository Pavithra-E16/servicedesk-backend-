package com.sconex.ticketmanagement.worklog;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalTime;

import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;

public final class WorklogCalculator {

    private WorklogCalculator() {
    }

    /** Hours rounded to two decimals. An end before the start means the work ran past midnight. */
    public static BigDecimal hours(LocalTime start, LocalTime end, boolean allowOvernight) {
        long minutes = Duration.between(start.withSecond(0).withNano(0), end.withSecond(0).withNano(0)).toMinutes();
        if (minutes == 0) {
            throw invalid("Start and end time cannot be the same");
        }
        if (minutes < 0) {
            if (!allowOvernight) {
                throw invalid("End time must be after start time (overnight work is disabled for this project)");
            }
            minutes += 24 * 60;
        }
        return BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
    }

    private static ApiException invalid(String message) {
        return new ApiException(ErrorCode.INVALID_WORKLOG, message);
    }
}
