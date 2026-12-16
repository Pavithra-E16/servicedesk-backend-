package com.sconex.ticketmanagement.ticket.history;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketHistoryRepository extends JpaRepository<TicketHistory, Long> {
    List<TicketHistory> findByProjectIdAndTicketIdOrderById(Long projectId, Long ticketId);
}
