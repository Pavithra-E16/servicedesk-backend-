package com.sconex.ticketmanagement.attachment;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.security.ProjectContext;
import com.sconex.ticketmanagement.ticket.common.Ticket;
import com.sconex.ticketmanagement.ticket.common.TicketAccess;
import com.sconex.ticketmanagement.ticket.common.TicketStatus;
import com.sconex.ticketmanagement.ticket.history.TicketHistoryService;
import com.sconex.ticketmanagement.user.UserDirectory;
import com.sconex.ticketmanagement.user.UserDirectory.UserRef;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class AttachmentService {

    private final AttachmentRepository attachments;
    private final AttachmentValidator validator;
    private final FileStorage storage;
    private final TicketAccess ticketAccess;
    private final TicketHistoryService history;
    private final UserDirectory directory;
    private final TimeProvider time;

    public AttachmentView upload(Long projectId, Long ticketId, MultipartFile file) {
        var scoped = ticketAccess.load(projectId, ticketId);
        ProjectContext ctx = scoped.context();
        ctx.require("ATTACHMENT_UPLOAD");
        requireOpen(scoped.ticket());
        try {
            byte[] head;
            try (InputStream in = file.getInputStream()) {
                head = in.readNBytes(4096);
            }
            var valid = validator.validate(file.getOriginalFilename(), file.getSize(), head);
            String storedName = UUID.randomUUID() + "." + valid.extension();
            String key = projectId + "/" + storedName;
            try (InputStream in = file.getInputStream()) {
                storage.store(key, in);
            }
            deleteOnRollback(key);
            Attachment a = new Attachment();
            a.setTicketId(ticketId);
            a.setProjectId(projectId);
            a.setOriginalFileName(valid.fileName());
            a.setStoredFileName(storedName);
            a.setStorageKey(key);
            a.setFileSize(file.getSize());
            a.setMimeType(valid.mimeType());
            a.setUploadedBy(ctx.userId());
            a.setUploadedDate(time.now());
            attachments.save(a);
            history.record(scoped.ticket(), "ATTACHMENT_ADDED", null, a.getOriginalFileName(), null, ctx.userId());
            return views(List.of(a)).getFirst();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store attachment", e);
        }
    }

    @Transactional(readOnly = true)
    public List<AttachmentView> list(Long projectId, Long ticketId) {
        ticketAccess.load(projectId, ticketId);
        return views(attachments.findByProjectIdAndTicketIdAndDeletedFalseOrderById(projectId, ticketId));
    }

    @Transactional(readOnly = true)
    public Download download(Long projectId, Long attachmentId) {
        Attachment a = find(projectId, attachmentId);
        ticketAccess.load(projectId, a.getTicketId());
        return new Download(a.getOriginalFileName(), a.getMimeType(), storage.load(a.getStorageKey()));
    }

    /** Soft delete: metadata and content are retained for audit purposes. */
    public void delete(Long projectId, Long attachmentId) {
        Attachment a = find(projectId, attachmentId);
        var scoped = ticketAccess.load(projectId, a.getTicketId());
        ProjectContext ctx = scoped.context();
        requireOpen(scoped.ticket());
        if (!a.getUploadedBy().equals(ctx.userId())) {
            ctx.require("ATTACHMENT_DELETE");
        }
        a.setDeleted(true);
        history.record(scoped.ticket(), "ATTACHMENT_DELETED", a.getOriginalFileName(), null, null, ctx.userId());
    }

    private Attachment find(Long projectId, Long attachmentId) {
        return attachments.findByIdAndProjectIdAndDeletedFalse(attachmentId, projectId)
                .orElseThrow(() -> ApiException.notFound("Attachment"));
    }

    private void requireOpen(Ticket t) {
        if (t.getStatus() == TicketStatus.CLOSED) {
            throw new ApiException(ErrorCode.INVALID_ATTACHMENT, "Attachments of a closed ticket cannot change");
        }
    }

    private void deleteOnRollback(String key) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    storage.delete(key);
                }
            }
        });
    }

    private List<AttachmentView> views(List<Attachment> rows) {
        var names = directory.names(rows.stream().map(Attachment::getUploadedBy).toList());
        return rows.stream().map(a -> new AttachmentView(a.getId(), a.getTicketId(), a.getOriginalFileName(),
                a.getFileSize(), a.getMimeType(), names.ref(a.getUploadedBy()), a.getUploadedDate())).toList();
    }

    /** Storage keys and physical paths are never exposed. */
    public record AttachmentView(Long id, Long ticketId, String fileName, Long fileSize, String mimeType,
            UserRef uploadedBy, Instant uploadedDate) {
    }

    public record Download(String fileName, String mimeType, Resource content) {
    }
}
