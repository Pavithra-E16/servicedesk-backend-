package com.sconex.ticketmanagement.attachment;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AttachmentRepository extends JpaRepository<Attachment, Long> {

    List<Attachment> findByProjectIdAndTicketIdAndDeletedFalseOrderById(Long projectId, Long ticketId);

    Optional<Attachment> findByIdAndProjectIdAndDeletedFalse(Long id, Long projectId);
}
