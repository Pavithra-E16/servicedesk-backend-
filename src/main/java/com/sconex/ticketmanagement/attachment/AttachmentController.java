package com.sconex.ticketmanagement.attachment;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import com.sconex.ticketmanagement.attachment.AttachmentService.AttachmentView;
import com.sconex.ticketmanagement.security.AccessService;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/projects/{projectId}")
@RequiredArgsConstructor
public class AttachmentController {

    private final AttachmentService service;
    private final AccessService access;

    @PostMapping(path = "/tickets/{ticketId}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Upload a file (ATTACHMENT_UPLOAD)")
    public AttachmentView upload(@PathVariable Long projectId, @PathVariable Long ticketId,
            @RequestPart("file") MultipartFile file) {
        return service.upload(projectId, ticketId, file);
    }

    @GetMapping("/tickets/{ticketId}/attachments")
    public List<AttachmentView> list(@PathVariable Long projectId, @PathVariable Long ticketId) {
        return service.list(projectId, ticketId);
    }

    @GetMapping("/attachments/{attachmentId}/download")
    public ResponseEntity<Resource> download(@PathVariable Long projectId, @PathVariable Long attachmentId) {
        access.context(projectId);
        var file = service.download(projectId, attachmentId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.mimeType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.fileName(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(file.content());
    }

    @DeleteMapping("/attachments/{attachmentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete own upload, or any with ATTACHMENT_DELETE")
    public void delete(@PathVariable Long projectId, @PathVariable Long attachmentId) {
        access.context(projectId);
        service.delete(projectId, attachmentId);
    }
}
