package com.sconex.ticketmanagement.worklog;

import org.springframework.data.jpa.repository.JpaRepository;

public interface WorklogHistoryRepository extends JpaRepository<WorklogHistory, Long> {
}
