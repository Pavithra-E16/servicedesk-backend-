package com.sconex.ticketmanagement.ticket.common;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.data.jpa.domain.Specification;

import com.sconex.ticketmanagement.appgroup.SupportMember;
import com.sconex.ticketmanagement.common.RecordStatus;

import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;

final class TicketSpecifications {

    private TicketSpecifications() {
    }

    /** restriction, when not null, limits results as described in {@link TicketAccess}. */
    static Specification<Ticket> matching(Long projectId, TicketAccess.Restriction restriction, TicketFilter f,
            ZoneId zone) {
        return (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("projectId"), projectId));
            p.add(cb.isFalse(root.get("deleted")));
            if (restriction != null) {
                Predicate created = cb.equal(root.get("createdBy"), restriction.userId());
                if (restriction.includeSupportGroups()) {
                    Subquery<Long> supported = query.subquery(Long.class);
                    Root<SupportMember> member = supported.from(SupportMember.class);
                    supported.select(member.get("applicationGroupId")).where(
                            cb.equal(member.get("supportUserId"), restriction.userId()),
                            cb.equal(member.get("projectId"), projectId),
                            cb.equal(member.get("status"), RecordStatus.ACTIVE));
                    p.add(cb.or(created, cb.equal(root.get("assignedTo"), restriction.userId()),
                            root.get("applicationGroupId").in(supported)));
                } else {
                    p.add(created);
                }
            }
            if (f.type() != null) {
                p.add(cb.equal(root.get("ticketType"), f.type()));
            }
            if (f.status() != null) {
                p.add(cb.equal(root.get("status"), f.status()));
            }
            if (f.developerId() != null) {
                p.add(cb.equal(root.get("assignedTo"), f.developerId()));
            }
            if (Boolean.TRUE.equals(f.unassigned())) {
                p.add(cb.isNull(root.get("assignedTo")));
            }
            if (f.priority() != null) {
                Subquery<Long> sub = query.subquery(Long.class);
                Root<IncidentDetail> detail = sub.from(IncidentDetail.class);
                sub.select(detail.get("ticketId")).where(cb.equal(detail.get("priority"), f.priority()));
                p.add(root.get("id").in(sub));
            }
            if (f.q() != null && !f.q().isBlank()) {
                String like = "%" + f.q().trim().toLowerCase(Locale.ROOT) + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("summary")), like),
                        cb.like(cb.lower(root.get("ticketNumber")), like)));
            }
            range(p, cb, root, "createdDate", f.createdFrom(), f.createdTo(), zone);
            range(p, cb, root, "resolvedDate", f.resolvedFrom(), f.resolvedTo(), zone);
            return cb.and(p.toArray(Predicate[]::new));
        };
    }

    private static void range(List<Predicate> p, jakarta.persistence.criteria.CriteriaBuilder cb, Root<Ticket> root,
            String field, LocalDate from, LocalDate to, ZoneId zone) {
        if (from != null) {
            p.add(cb.greaterThanOrEqualTo(root.get(field), from.atStartOfDay(zone).toInstant()));
        }
        if (to != null) {
            p.add(cb.lessThan(root.get(field), to.plusDays(1).atStartOfDay(zone).toInstant()));
        }
    }
}
