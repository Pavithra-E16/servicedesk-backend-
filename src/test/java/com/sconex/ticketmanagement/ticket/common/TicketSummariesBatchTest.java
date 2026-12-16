package com.sconex.ticketmanagement.ticket.common;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.*;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.Test;

import com.sconex.ticketmanagement.user.User;
import com.sconex.ticketmanagement.user.UserDirectory;
import com.sconex.ticketmanagement.user.UserRepository;

/** An export can hold far more tickets than SQL Server accepts as parameters of one statement. */
class TicketSummariesBatchTest {

    @Test
    void largeExportsLookUpDetailsAndNamesInBatches() {
        IncidentDetailRepository incidents = mock(IncidentDetailRepository.class);
        UserRepository users = mock(UserRepository.class);
        List<Integer> incidentBatches = new ArrayList<>();
        List<Integer> userBatches = new ArrayList<>();
        when(incidents.findAllById(anyIterable())).thenAnswer(call -> {
            List<IncidentDetail> found = stream(call.getArgument(0)).map(id -> {
                IncidentDetail d = new IncidentDetail();
                d.setTicketId(id);
                d.setPriority(Priority.P1);
                return d;
            }).toList();
            incidentBatches.add(found.size());
            return found;
        });
        when(users.findAllById(anyIterable())).thenAnswer(call -> {
            List<User> found = stream(call.getArgument(0)).map(id -> {
                User u = new User();
                u.setId(id);
                u.setFullName("User " + id);
                return u;
            }).toList();
            userBatches.add(found.size());
            return found;
        });
        TicketService service = new TicketService(null, incidents, null, null, null, null, null, null, null, null,
                null, new UserDirectory(users), null, null, null);

        var summaries = service.summaries(LongStream.rangeClosed(1, 2500).mapToObj(id -> {
            Ticket t = new Ticket();
            t.setId(id);
            t.setTicketType(TicketType.INCIDENT);
            t.setCreatedBy(id);
            return t;
        }).toList());

        assertEquals(List.of(1000, 1000, 500), incidentBatches);
        assertEquals(List.of(1000, 1000, 500), userBatches);
        assertEquals(Priority.P1, summaries.getLast().priority());
        assertEquals("User 2500", summaries.getLast().createdBy().name());
    }

    @SuppressWarnings("unchecked")
    private static java.util.stream.Stream<Long> stream(Object ids) {
        return StreamSupport.stream(((Iterable<Long>) ids).spliterator(), false);
    }
}
