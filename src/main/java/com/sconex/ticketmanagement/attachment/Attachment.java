package com.sconex.ticketmanagement.attachment;

import java.time.Instant;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "attachments")
@Getter
@Setter
public class Attachment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long ticketId;
    private Long projectId;
    private String originalFileName;
    private String storedFileName;
    private String storageKey;
    private Long fileSize;
    private String mimeType;
    private Long uploadedBy;
    private Instant uploadedDate;
    private boolean deleted;
}
