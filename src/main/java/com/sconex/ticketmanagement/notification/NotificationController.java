package com.sconex.ticketmanagement.notification;

import java.util.Map;

import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import com.sconex.ticketmanagement.common.PageResponse;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService service;

    @GetMapping
    public PageResponse<NotificationView> list(Pageable pageable) {
        return service.list(false, pageable);
    }

    @GetMapping("/unread")
    public PageResponse<NotificationView> unread(Pageable pageable) {
        return service.list(true, pageable);
    }

    @PatchMapping("/{notificationId}/read")
    public NotificationView read(@PathVariable Long notificationId) {
        return service.markRead(notificationId);
    }

    @PatchMapping("/read-all")
    public Map<String, Integer> readAll() {
        return Map.of("updated", service.markAllRead());
    }
}
