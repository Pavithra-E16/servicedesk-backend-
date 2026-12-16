package com.sconex.ticketmanagement.attachment;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.sconex.ticketmanagement.config.AppProperties;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import lombok.RequiredArgsConstructor;

/** Validates name, size, extension and that the content matches the extension. */
@Component
@RequiredArgsConstructor
public class AttachmentValidator {

    private static final byte[] ZIP = { 'P', 'K', 3, 4 };

    private static final Map<String, Type> TYPES = Map.ofEntries(
            Map.entry("pdf", new Type("application/pdf", "%PDF".getBytes(StandardCharsets.US_ASCII))),
            Map.entry("png", new Type("image/png", new byte[] { (byte) 0x89, 'P', 'N', 'G' })),
            Map.entry("jpg", new Type("image/jpeg", new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF })),
            Map.entry("jpeg", new Type("image/jpeg", new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF })),
            Map.entry("gif", new Type("image/gif", "GIF8".getBytes(StandardCharsets.US_ASCII))),
            Map.entry("txt", new Type("text/plain", null)),
            Map.entry("log", new Type("text/plain", null)),
            Map.entry("csv", new Type("text/csv", null)),
            Map.entry("docx", new Type("application/vnd.openxmlformats-officedocument.wordprocessingml.document", ZIP)),
            Map.entry("xlsx", new Type("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", ZIP)),
            Map.entry("pptx",
                    new Type("application/vnd.openxmlformats-officedocument.presentationml.presentation", ZIP)),
            Map.entry("zip", new Type("application/zip", ZIP)));

    private final AppProperties properties;

    public Validated validate(String originalName, long size, byte[] head) {
        String name = cleanName(originalName);
        if (size <= 0) {
            throw invalid("File is empty");
        }
        if (size > properties.attachments().maxSize().toBytes()) {
            throw invalid("File exceeds the maximum size of " + properties.attachments().maxSize().toMegabytes() + " MB");
        }
        int dot = name.lastIndexOf('.');
        String extension = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        Type type = TYPES.get(extension);
        if (type == null || !properties.attachments().allowedExtensions().contains(extension)) {
            throw invalid("File type is not allowed");
        }
        boolean matches = type.magic() == null ? isText(head)
                : head.length >= type.magic().length
                        && Arrays.equals(head, 0, type.magic().length, type.magic(), 0, type.magic().length);
        if (!matches) {
            throw invalid("File content does not match its extension");
        }
        return new Validated(name, extension, type.mime());
    }

    /** Strips any directory part and control characters. */
    static String cleanName(String original) {
        if (original == null) {
            throw invalid("File name is required");
        }
        String name = original.substring(Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1)
                .replaceAll("[\\p{Cntrl}\"<>:|?*]", "_").trim();
        if (name.isEmpty() || name.startsWith(".")) {
            throw invalid("Invalid file name");
        }
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    private static boolean isText(byte[] head) {
        for (byte b : head) {
            if (b == 0) {
                return false;
            }
        }
        return true;
    }

    private static ApiException invalid(String message) {
        return new ApiException(ErrorCode.INVALID_ATTACHMENT, message);
    }

    private record Type(String mime, byte[] magic) {
    }

    public record Validated(String fileName, String extension, String mimeType) {
    }
}
