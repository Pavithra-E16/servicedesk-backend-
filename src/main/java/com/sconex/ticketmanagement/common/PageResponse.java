package com.sconex.ticketmanagement.common;

import java.util.List;
import java.util.function.Function;

import org.springframework.data.domain.Page;

public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    public static <T> PageResponse<T> of(Page<T> p) {
        return new PageResponse<>(p.getContent(), p.getNumber(), p.getSize(), p.getTotalElements(), p.getTotalPages());
    }

    public static <E, T> PageResponse<T> of(Page<E> p, Function<List<E>, List<T>> mapper) {
        return new PageResponse<>(mapper.apply(p.getContent()), p.getNumber(), p.getSize(), p.getTotalElements(),
                p.getTotalPages());
    }
}
