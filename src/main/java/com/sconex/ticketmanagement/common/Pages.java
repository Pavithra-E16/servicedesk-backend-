package com.sconex.ticketmanagement.common;

import java.util.Set;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;

/** Bounds page size and only allows sorting on whitelisted properties. */
public final class Pages {

    private static final int MAX_SIZE = 100;

    private Pages() {
    }

    public static Pageable safe(Pageable in, Sort fallback, String... sortable) {
        Set<String> allowed = Set.of(sortable);
        for (Sort.Order order : in.getSort()) {
            if (!allowed.contains(order.getProperty())) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED,
                        "Cannot sort by '" + order.getProperty() + "'. Allowed: " + allowed);
            }
        }
        return PageRequest.of(in.getPageNumber(), Math.min(in.getPageSize(), MAX_SIZE),
                in.getSort().isSorted() ? in.getSort() : fallback);
    }
}
