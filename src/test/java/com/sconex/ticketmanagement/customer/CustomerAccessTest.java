package com.sconex.ticketmanagement.customer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.project.Project;
import com.sconex.ticketmanagement.security.ProjectContext;

@ExtendWith(MockitoExtension.class)
class CustomerAccessTest {

    @Mock BusinessCustomerRepository customers;
    @Mock CustomerUserRepository customerUsers;
    @InjectMocks CustomerAccess access;

    private Project project;

    @BeforeEach
    void project() {
        project = new Project();
        project.setId(5L);
    }

    private ProjectContext ctx(String... permissions) {
        return new ProjectContext(project, 42L, Set.of(permissions));
    }

    private BusinessCustomer customer(long id, RecordStatus status) {
        BusinessCustomer c = new BusinessCustomer();
        c.setId(id);
        c.setProjectId(5L);
        c.setStatus(status);
        return c;
    }

    @Test
    void whoeverSeesAllTicketsSeesAllCustomers() {
        var visible = access.visibility(ctx("TICKET_VIEW_ALL"));
        assertFalse(visible.restricted());
        assertTrue(visible.allows(1L));
        verifyNoInteractions(customerUsers);
    }

    @Test
    void othersSeeOnlyCustomersTheyBelongTo() {
        when(customerUsers.customerIdsOf(5L, 42L, RecordStatus.ACTIVE)).thenReturn(List.of(1L));
        var visible = access.visibility(ctx("TICKET_VIEW_OWN"));
        assertTrue(visible.restricted());
        assertTrue(visible.allows(1L));
        assertFalse(visible.allows(2L));
    }

    @Test
    void aUserWithNoCustomersSeesNoneAndTheQueryListIsNeverEmpty() {
        when(customerUsers.customerIdsOf(5L, 42L, RecordStatus.ACTIVE)).thenReturn(List.of());
        var visible = access.visibility(ctx("TICKET_VIEW_OWN"));
        assertFalse(visible.allows(1L));
        assertFalse(visible.queryIds().isEmpty());
    }

    @Test
    void invisibleAndUnknownCustomersLookTheSame() {
        when(customerUsers.customerIdsOf(5L, 42L, RecordStatus.ACTIVE)).thenReturn(List.of(1L));
        when(customers.findByIdAndProjectId(2L, 5L)).thenReturn(Optional.of(customer(2L, RecordStatus.ACTIVE)));
        when(customers.findByIdAndProjectId(3L, 5L)).thenReturn(Optional.empty());
        ProjectContext ctx = ctx("TICKET_VIEW_OWN");
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(ApiException.class, () -> access.load(ctx, 2L)).code());
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(ApiException.class, () -> access.load(ctx, 3L)).code());
    }

    @Test
    void inactiveCustomersCannotGainChildren() {
        when(customers.findByIdAndProjectId(1L, 5L)).thenReturn(Optional.of(customer(1L, RecordStatus.INACTIVE)));
        ApiException e = assertThrows(ApiException.class, () -> access.loadActive(ctx("TICKET_VIEW_ALL"), 1L));
        assertEquals(ErrorCode.INACTIVE_RESOURCE, e.code());
    }
}
