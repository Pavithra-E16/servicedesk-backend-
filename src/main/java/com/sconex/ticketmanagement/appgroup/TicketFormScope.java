package com.sconex.ticketmanagement.appgroup;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.customer.CustomerUserRepository;
import com.sconex.ticketmanagement.security.ProjectContext;
import lombok.RequiredArgsConstructor;

/**
 * Which customers and groups a caller may use on the ticket form. It mirrors the ticket list rule and needs no
 * customer or application permission: TICKET_VIEW_ALL may use everything; otherwise the caller's own customers
 * with the groups actively assigned to them and, with TICKET_VIEW_GROUP, the groups they actively support.
 */
@Component
@RequiredArgsConstructor
public class TicketFormScope {

    private final CustomerUserRepository customerUsers;
    private final SupportMemberRepository supportMembers;
    private final CustomerApplicationGroupRepository assignments;

    /**
     * all = true means no restriction; the id sets are only consulted otherwise. customerIds are the caller's own
     * active customers, groupIds the groups they support, linkedGroupIds the groups actively assigned to one of
     * their customers.
     */
    public record Scope(boolean all, Set<Long> customerIds, Set<Long> groupIds, Set<Long> linkedGroupIds) {

        public boolean allowsCustomer(Long customerId) {
            return all || customerIds.contains(customerId);
        }

        /** The caller supports the group, or an ACTIVE assignment links it to one of the caller's customers. */
        public boolean allowsGroup(ApplicationGroup g) {
            return all || groupIds.contains(g.getId()) || linkedGroupIds.contains(g.getId());
        }

        /** Whether the caller may raise a ticket for this customer through this group. */
        public boolean allowsCustomerForGroup(Long groupId, Long customerId) {
            return all || groupIds.contains(groupId) || customerIds.contains(customerId);
        }

        /** Never empty, so it can be bound to an IN clause. */
        public List<Long> customerQueryIds() {
            return customerIds.isEmpty() ? List.of(-1L) : List.copyOf(customerIds);
        }

        public List<Long> groupQueryIds() {
            return groupIds.isEmpty() ? List.of(-1L) : List.copyOf(groupIds);
        }
    }

    public Scope of(ProjectContext ctx) {
        if (ctx.has("TICKET_VIEW_ALL")) {
            return new Scope(true, Set.of(), Set.of(), Set.of());
        }
        Set<Long> customers = new HashSet<>(
                customerUsers.customerIdsOf(ctx.projectId(), ctx.userId(), RecordStatus.ACTIVE));
        Set<Long> groups = new HashSet<>();
        if (ctx.has("TICKET_VIEW_GROUP")) {
            supportMembers.findBySupportUserIdAndProjectIdAndStatusOrderById(ctx.userId(), ctx.projectId(),
                    RecordStatus.ACTIVE).forEach(m -> groups.add(m.getApplicationGroupId()));
        }
        Set<Long> linked = customers.isEmpty() ? Set.of()
                : new HashSet<>(assignments.activeGroupIdsOfCustomers(ctx.projectId(), customers,
                        RecordStatus.ACTIVE));
        return new Scope(false, customers, groups, linked);
    }
}
