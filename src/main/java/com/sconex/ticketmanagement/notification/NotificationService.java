package com.sconex.ticketmanagement.notification;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.common.Pages;
import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.security.CurrentUser;
import com.sconex.ticketmanagement.ticket.common.TicketAccess;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class NotificationService {

    private final NotificationRepository repository;
    private final ApplicationEventPublisher events;
    private final CurrentUser currentUser;
    private final TimeProvider time;
    private final TicketAccess ticketAccess;

    public void notify(Collection<Long> userIds, Long projectId, Long ticketId, NotificationType type,
            String message) {
        String text = message.length() > 500 ? message.substring(0, 500) : message;
        userIds.stream().filter(Objects::nonNull).distinct()
                .filter(userId -> ticketId == null || ticketAccess.mayBeToldAbout(userId, projectId, ticketId))
                .forEach(userId -> {
            Notification n = new Notification();
            n.setUserId(userId);
            n.setProjectId(projectId);
            n.setTicketId(ticketId);
            n.setNotificationType(type);
            n.setMessage(text);
            n.setCreatedDate(time.now());
            repository.save(n);
            events.publishEvent(new NotificationCreatedEvent(userId, projectId, ticketId, type, text));
        });
    }

    @Transactional(readOnly = true)
    public PageResponse<NotificationView> list(boolean unreadOnly, Pageable pageable) {
        Pageable safe = Pages.safe(pageable, Sort.by(Sort.Direction.DESC, "id"), "id", "createdDate");
        Long userId = currentUser.id();
        // Older notifications about a ticket the user can no longer open are not shown.
        List<Long> restricted = repository.projectIdsOf(userId).stream()
                .filter(projectId -> ticketAccess.isGroupRestricted(userId, projectId)).toList();
        var page = repository.visible(userId, unreadOnly, restricted.isEmpty() ? List.of(-1L) : restricted, safe);
        return PageResponse.of(page.map(NotificationView::of));
    }

    public NotificationView markRead(Long id) {
        Notification n = repository.findByIdAndUserId(id, currentUser.id())
                .filter(x -> x.getTicketId() == null
                        || ticketAccess.mayBeToldAbout(x.getUserId(), x.getProjectId(), x.getTicketId()))
                .orElseThrow(() -> ApiException.notFound("Notification"));
        if (!n.isRead()) {
            n.setRead(true);
            n.setReadDate(time.now());
        }
        return NotificationView.of(n);
    }

    public int markAllRead() {
        return repository.markAllRead(currentUser.id(), time.now());
    }
}
