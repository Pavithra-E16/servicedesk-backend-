package com.sconex.ticketmanagement.dashboard;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.sconex.ticketmanagement.dashboard.DashboardDtos.*;
import com.sconex.ticketmanagement.ticket.common.TicketFilter;
import lombok.RequiredArgsConstructor;

/** Aggregate queries. Every query is built on {@link Where}, which always pins the project. */
@Repository
@RequiredArgsConstructor
public class DashboardRepository {

    private static final String FROM = " from tickets t left join incident_details i on i.ticket_id = t.id ";

    private final NamedParameterJdbcTemplate jdbc;

    public Map<String, Long> countBy(String column, Long projectId, Long groupViewer, TicketFilter filter, ZoneId zone) {
        Where w = new Where(projectId, groupViewer, filter, zone);
        Map<String, Long> result = new TreeMap<>();
        jdbc.query("select " + column + " as k, count(*) as c" + FROM + w.sql + " group by " + column, w.params,
                rs -> {
                    String key = rs.getString("k");
                    if (key != null) {
                        result.put(key, rs.getLong("c"));
                    }
                });
        return result;
    }

    public long countUnassignedOpen(Long projectId, Long groupViewer, TicketFilter filter, ZoneId zone) {
        Where w = new Where(projectId, groupViewer, filter, zone);
        return jdbc.queryForObject("select count(*)" + FROM + w.sql
                + " and t.assigned_to is null and t.status not in ('RESOLVED','CLOSED')", w.params, Long.class);
    }

    public List<DeveloperWorkload> developerWorkload(Long projectId, Long groupViewer, TicketFilter filter,
            ZoneId zone) {
        Where w = new Where(projectId, groupViewer, filter, zone);
        Map<Long, long[]> counts = new TreeMap<>();
        jdbc.query("select t.assigned_to as d, t.status as s, count(*) as c" + FROM + w.sql
                + " and t.assigned_to is not null group by t.assigned_to, t.status", w.params, rs -> {
                    long[] v = counts.computeIfAbsent(rs.getLong("d"), k -> new long[3]);
                    int slot = switch (rs.getString("s")) {
                        case "RESOLVED" -> 1;
                        case "CLOSED" -> 2;
                        default -> 0;
                    };
                    v[slot] += rs.getLong("c");
                });
        Map<Long, BigDecimal> hours = new HashMap<>();
        jdbc.query("select wl.developer_id as d, sum(wl.total_hours) as h from worklogs wl "
                + "where wl.deleted = 0 and wl.ticket_id in (select t.id" + FROM + w.sql + ") group by wl.developer_id",
                w.params, rs -> {
                    hours.put(rs.getLong("d"), rs.getBigDecimal("h"));
                });
        Set<Long> ids = new TreeSet<>(counts.keySet());
        ids.addAll(hours.keySet());
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<Long, String> names = new HashMap<>();
        jdbc.query("select id, full_name from users where id in (:ids)", new MapSqlParameterSource("ids", ids),
                rs -> {
                    names.put(rs.getLong("id"), rs.getString("full_name"));
                });
        return ids.stream().map(id -> {
            long[] v = counts.getOrDefault(id, new long[3]);
            return new DeveloperWorkload(id, names.get(id), v[0], v[1], v[2], hours.getOrDefault(id, BigDecimal.ZERO));
        }).toList();
    }

    public BigDecimal totalHours(Long projectId, Long groupViewer, TicketFilter filter, ZoneId zone) {
        Where w = new Where(projectId, groupViewer, filter, zone);
        return jdbc.queryForObject("select coalesce(sum(wl.total_hours), 0) from worklogs wl where wl.deleted = 0 "
                + "and wl.ticket_id in (select t.id" + FROM + w.sql + ")", w.params, BigDecimal.class);
    }

    /** Daily buckets in the project's time zone, limited to timestamps at or after since. */
    public List<DailyCount> perDay(String column, Long projectId, Long groupViewer, TicketFilter filter, ZoneId zone,
            Instant since) {
        Where w = new Where(projectId, groupViewer, filter, zone);
        w.params.addValue("since", utc(since));
        List<LocalDate> days = jdbc.query("select " + column + " as d" + FROM + w.sql + " and " + column + " >= :since",
                w.params, (rs, n) -> rs.getObject("d", LocalDateTime.class).toInstant(ZoneOffset.UTC)
                        .atZone(zone).toLocalDate());
        return days.stream().collect(Collectors.groupingBy(d -> d, TreeMap::new, Collectors.counting()))
                .entrySet().stream().map(e -> new DailyCount(e.getKey(), e.getValue())).toList();
    }

    public List<ProjectSummary> projectSummaries() {
        return jdbc.query("""
                select p.id, p.code, p.name, p.status,
                       count(t.id) as total,
                       coalesce(sum(case when t.status in ('NEW','ASSIGNED','IN_PROGRESS') then 1 else 0 end), 0) as o,
                       coalesce(sum(case when t.status = 'RESOLVED' then 1 else 0 end), 0) as r,
                       coalesce(sum(case when t.status = 'CLOSED' then 1 else 0 end), 0) as c,
                       (select coalesce(sum(w.total_hours), 0) from worklogs w
                         where w.project_id = p.id and w.deleted = 0) as h
                  from projects p left join tickets t on t.project_id = p.id and t.is_deleted = 0
                 group by p.id, p.code, p.name, p.status
                 order by p.code
                """, (rs, n) -> new ProjectSummary(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
                rs.getString("status"), rs.getLong("total"), rs.getLong("o"), rs.getLong("r"), rs.getLong("c"),
                rs.getBigDecimal("h")));
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static final class Where {
        private final StringBuilder sql = new StringBuilder(" where t.project_id = :projectId and t.is_deleted = 0");
        private final MapSqlParameterSource params = new MapSqlParameterSource();

        Where(Long projectId, Long groupViewer, TicketFilter f, ZoneId zone) {
            params.addValue("projectId", projectId);
            // The TICKET_VIEW_GROUP rule, see TicketAccess.
            add(groupViewer, " and (t.created_by = :viewer or t.assigned_to = :viewer or t.application_group_id in"
                    + " (select s.application_group_id from application_group_support_members s"
                    + " where s.support_user_id = :viewer and s.project_id = :projectId and s.status = 'ACTIVE'))",
                    "viewer");
            add(f.type() == null ? null : f.type().name(), " and t.ticket_type = :type", "type");
            add(f.status() == null ? null : f.status().name(), " and t.status = :status", "status");
            add(f.priority() == null ? null : f.priority().name(), " and i.priority = :priority", "priority");
            add(f.developerId(), " and t.assigned_to = :developerId", "developerId");
            if (Boolean.TRUE.equals(f.unassigned())) {
                sql.append(" and t.assigned_to is null");
            }
            add(start(f.createdFrom(), zone), " and t.created_date >= :createdFrom", "createdFrom");
            add(end(f.createdTo(), zone), " and t.created_date < :createdTo", "createdTo");
            add(start(f.resolvedFrom(), zone), " and t.resolved_date >= :resolvedFrom", "resolvedFrom");
            add(end(f.resolvedTo(), zone), " and t.resolved_date < :resolvedTo", "resolvedTo");
        }

        private void add(Object value, String clause, String name) {
            if (value != null) {
                sql.append(clause);
                params.addValue(name, value);
            }
        }

        private static LocalDateTime start(LocalDate date, ZoneId zone) {
            return date == null ? null : utc(date.atStartOfDay(zone).toInstant());
        }

        private static LocalDateTime end(LocalDate date, ZoneId zone) {
            return date == null ? null : start(date.plusDays(1), zone);
        }
    }
}
