package com.sconex.ticketmanagement.ticket.common;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TicketRepository extends JpaRepository<Ticket, Long>, JpaSpecificationExecutor<Ticket> {

    Optional<Ticket> findByIdAndProjectIdAndDeletedFalse(Long id, Long projectId);

    @Query("""
            select t.id from Ticket t
            where t.status = com.sconex.ticketmanagement.ticket.common.TicketStatus.RESOLVED
              and t.autoCloseDate <= :now
            order by t.autoCloseDate
            """)
    List<Long> findDueForClose(@Param("now") Instant now, Pageable limit);

    /** Conditional update: only one instance can win, and only after the deadline. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Ticket t set t.status = com.sconex.ticketmanagement.ticket.common.TicketStatus.CLOSED,
                   t.closedDate = :now, t.updatedDate = :now, t.updatedBy = null, t.version = t.version + 1
             where t.id = :id and t.status = com.sconex.ticketmanagement.ticket.common.TicketStatus.RESOLVED
               and t.autoCloseDate <= :now
            """)
    int closeIfDue(@Param("id") Long id, @Param("now") Instant now);

    /** Conditional update: succeeds only while now is strictly before the auto-close deadline. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Ticket t set t.status = com.sconex.ticketmanagement.ticket.common.TicketStatus.IN_PROGRESS,
                   t.resolvedBy = null, t.resolvedDate = null, t.autoCloseDate = null,
                   t.reopenedBy = :userId, t.reopenedDate = :now, t.reopenReason = :reason,
                   t.updatedBy = :userId, t.updatedDate = :now, t.version = t.version + 1
             where t.id = :id and t.projectId = :projectId
               and t.status = com.sconex.ticketmanagement.ticket.common.TicketStatus.RESOLVED
               and t.autoCloseDate > :now
            """)
    int reopenIfOpenWindow(@Param("id") Long id, @Param("projectId") Long projectId, @Param("userId") Long userId,
            @Param("reason") String reason, @Param("now") Instant now);
}
