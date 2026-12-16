package com.sconex.ticketmanagement.notification;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.sconex.ticketmanagement.ticket.common.TicketAccess;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    @Query("select distinct n.projectId from Notification n where n.userId = :viewer and n.ticketId is not null")
    List<Long> projectIdsOf(@Param("viewer") Long userId);

    /** In the restricted projects, only notifications about tickets the user may still see. */
    @Query("select n from Notification n where n.userId = :viewer and (:unreadOnly = false or n.read = false)"
            + " and (n.ticketId is null or n.projectId not in :restricted or n.ticketId in"
            + " (select t.id from Ticket t where " + TicketAccess.GROUP_VISIBLE_JPQL + "))")
    Page<Notification> visible(@Param("viewer") Long userId, @Param("unreadOnly") boolean unreadOnly,
            @Param("restricted") List<Long> restricted, Pageable pageable);

    Optional<Notification> findByIdAndUserId(Long id, Long userId);

    @Modifying(clearAutomatically = true)
    @Query("update Notification n set n.read = true, n.readDate = :now where n.userId = :userId and n.read = false")
    int markAllRead(@Param("userId") Long userId, @Param("now") Instant now);
}
