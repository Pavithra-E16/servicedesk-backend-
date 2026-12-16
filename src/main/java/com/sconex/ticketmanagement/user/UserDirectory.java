package com.sconex.ticketmanagement.user;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Component;

import com.sconex.ticketmanagement.common.Batches;

import lombok.RequiredArgsConstructor;

/** Batched id to display-name lookup, used to avoid N+1 queries in list responses. */
@Component
@RequiredArgsConstructor
public class UserDirectory {

    private final UserRepository users;

    public Names names(Collection<Long> ids) {
        Map<Long, String> map = new HashMap<>();
        Batches.load(ids.stream().filter(Objects::nonNull).distinct().toList(), users::findAllById)
                .forEach(u -> map.put(u.getId(), u.getFullName()));
        return new Names(map);
    }

    public static final class Names {
        private final Map<Long, String> map;

        private Names(Map<Long, String> map) {
            this.map = map;
        }

        public UserRef ref(Long id) {
            return id == null ? null : new UserRef(id, map.get(id));
        }
    }

    public record UserRef(Long id, String name) {
    }
}
