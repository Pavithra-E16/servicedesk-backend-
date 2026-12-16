package com.sconex.ticketmanagement.common;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import lombok.RequiredArgsConstructor;

/**
 * Read-only dependency checks used by the DELETE endpoints. Every query is parameterised and the
 * table/column names are fixed in code, never taken from a request.
 */
@Component
@RequiredArgsConstructor
public class DeletionGuard {

    private final JdbcTemplate jdbc;

    /** A table/column pair that may reference the record being deleted. */
    public record Ref(String label, String sql) {
    }

    public static Ref ref(String label, String sql) {
        return new Ref(label, sql);
    }

    public long count(String sql, Object... args) {
        Long n = jdbc.queryForObject(sql, Long.class, args);
        return n == null ? 0 : n;
    }

    /** Throws 409 naming every kind of dependent record found. Each sql must be a count query with one id parameter. */
    public void requireNoDependents(String entity, Long id, List<Ref> refs) {
        List<String> found = refs.stream().filter(r -> count(r.sql(), repeat(id, r.sql())) > 0).map(Ref::label)
                .toList();
        if (!found.isEmpty()) {
            throw new ApiException(ErrorCode.CONSTRAINT_VIOLATION,
                    entity + " cannot be deleted because related records exist: " + String.join(", ", found));
        }
    }

    private static Object[] repeat(Long id, String sql) {
        Object[] args = new Object[(int) sql.chars().filter(c -> c == '?').count()];
        java.util.Arrays.fill(args, id);
        return args;
    }

    public static void requireValidId(Long id) {
        if (id == null || id <= 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Invalid id");
        }
    }
}
