package com.sconex.ticketmanagement.ticket.history;

import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.ticket.common.Ticket;
import com.sconex.ticketmanagement.ticket.common.TicketAccess;
import com.sconex.ticketmanagement.ticket.common.TicketDtos.HistoryView;
import com.sconex.ticketmanagement.user.UserDirectory;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class TicketHistoryService {

    private final TicketHistoryRepository repository;
    private final TicketAccess ticketAccess;
    private final UserDirectory directory;
    private final TimeProvider time;

    /** Always part of the change it describes. A null changedBy means the system. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Ticket ticket, String action, String oldValue, String newValue, String comments,
            Long changedBy) {
        TicketHistory h = new TicketHistory();
        h.setTicketId(ticket.getId());
        h.setProjectId(ticket.getProjectId());
        h.setActionType(action);
        h.setOldValue(cut(oldValue, 4000));
        h.setNewValue(cut(newValue, 4000));
        h.setComments(cut(comments, 1000));
        h.setChangedBy(changedBy);
        h.setChangedDate(time.now());
        repository.save(h);
    }

    @Transactional(readOnly = true)
    public List<HistoryView> list(Long projectId, Long ticketId) {
        ticketAccess.load(projectId, ticketId);
        List<TicketHistory> rows = repository.findByProjectIdAndTicketIdOrderById(projectId, ticketId);
        var names = directory.names(rows.stream().map(TicketHistory::getChangedBy).filter(Objects::nonNull).toList());
        return rows.stream().map(h -> new HistoryView(h.getId(), h.getActionType(), h.getOldValue(), h.getNewValue(),
                h.getComments(), names.ref(h.getChangedBy()), h.getChangedDate())).toList();
    }

    private static String cut(String s, int max) {
        return s != null && s.length() > max ? s.substring(0, max) : s;
    }
}
