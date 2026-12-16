package com.sconex.ticketmanagement.common;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;

/** Splits large id lookups, because SQL Server rejects a statement with more than 2100 parameters. */
public final class Batches {

    static final int SIZE = 1000;

    private Batches() {
    }

    public static <K, T> List<T> load(Collection<K> ids, Function<List<K>, ? extends Iterable<T>> loader) {
        List<K> all = List.copyOf(ids);
        List<T> result = new ArrayList<>();
        for (int from = 0; from < all.size(); from += SIZE) {
            loader.apply(all.subList(from, Math.min(from + SIZE, all.size()))).forEach(result::add);
        }
        return result;
    }
}
