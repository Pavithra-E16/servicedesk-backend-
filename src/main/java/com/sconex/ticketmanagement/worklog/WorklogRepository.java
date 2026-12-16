package com.sconex.ticketmanagement.worklog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.sconex.ticketmanagement.ticket.common.TicketAccess;

public interface WorklogRepository extends JpaRepository<Worklog, Long> {

    /** A null viewer means no restriction, otherwise only worklogs of tickets that user may see. */
    String VISIBLE = " and (:viewer is null or w.ticketId in (select t.id from Ticket t where t.projectId ="
            + " :projectId and " + TicketAccess.GROUP_VISIBLE_JPQL + "))";

    Optional<Worklog> findByIdAndProjectIdAndDeletedFalse(Long id, Long projectId);

    @Query("""
            select w from Worklog w where w.projectId = :projectId and w.deleted = false
              and (:ticketId is null or w.ticketId = :ticketId)
              and (:developerId is null or w.developerId = :developerId)
              and (:from is null or w.workDate >= :from) and (:to is null or w.workDate <= :to)
            """ + VISIBLE)
    Page<Worklog> search(@Param("projectId") Long projectId, @Param("ticketId") Long ticketId,
            @Param("developerId") Long developerId, @Param("from") LocalDate from, @Param("to") LocalDate to,
            @Param("viewer") Long viewer, Pageable pageable);

    @Query("""
            select coalesce(sum(w.totalHours), 0) from Worklog w where w.projectId = :projectId and w.deleted = false
              and (:ticketId is null or w.ticketId = :ticketId)
              and (:developerId is null or w.developerId = :developerId)
              and (:from is null or w.workDate >= :from) and (:to is null or w.workDate <= :to)
            """ + VISIBLE)
    BigDecimal total(@Param("projectId") Long projectId, @Param("ticketId") Long ticketId,
            @Param("developerId") Long developerId, @Param("from") LocalDate from, @Param("to") LocalDate to,
            @Param("viewer") Long viewer);

    default BigDecimal totalForTicket(Long projectId, Long ticketId) {
        return total(projectId, ticketId, null, null, null, null);
    }

    @Query("""
            select w.developerId as developerId, sum(w.totalHours) as hours from Worklog w
             where w.projectId = :projectId and w.deleted = false group by w.developerId
            """)
    List<DeveloperHours> hoursByDeveloper(@Param("projectId") Long projectId);

    interface DeveloperHours {
        Long getDeveloperId();

        BigDecimal getHours();
    }
}
