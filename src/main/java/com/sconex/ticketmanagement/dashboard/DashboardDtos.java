package com.sconex.ticketmanagement.dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public final class DashboardDtos {

    private DashboardDtos() {
    }

    public record Dashboard(long total, long incidents, long problems, long enhancements, long open, long assigned,
            long inProgress, long resolved, long closed, long unassigned, Map<String, Long> byStatus,
            Map<String, Long> byType, Map<String, Long> byPriority, List<DeveloperWorkload> developerWorkload,
            BigDecimal totalWorklogHours, List<DailyCount> createdOverTime, List<DailyCount> resolvedOverTime) {
    }

    public record DeveloperWorkload(Long developerId, String developerName, long openTickets, long resolvedTickets,
            long closedTickets, BigDecimal loggedHours) {
    }

    public record DailyCount(LocalDate date, long count) {
    }

    public record ProjectSummary(Long projectId, String projectCode, String projectName, String status, long total,
            long open, long resolved, long closed, BigDecimal totalWorklogHours) {
    }
}
