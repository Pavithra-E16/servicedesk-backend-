package com.sconex.ticketmanagement.ticket.assignment;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AssignmentHistoryRepository extends JpaRepository<AssignmentHistory, Long> {
    List<AssignmentHistory> findByProjectIdAndTicketIdOrderById(Long projectId, Long ticketId);
}
