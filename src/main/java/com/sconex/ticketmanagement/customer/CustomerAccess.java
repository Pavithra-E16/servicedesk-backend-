package com.sconex.ticketmanagement.customer;

import java.util.List;

import org.springframework.stereotype.Component;

import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.security.ProjectContext;
import lombok.RequiredArgsConstructor;

/**
 * Customer-level access on top of the Phase 1 project check. A caller holding TICKET_VIEW_ALL
 * (administrators) or TICKET_VIEW_GROUP (developers) sees every customer. Everybody else, in practice
 * business users, sees only customers they are actively associated with. Unknown and invisible ids both
 * answer 404 so ids cannot be probed.
 */
@Component
@RequiredArgsConstructor
public class CustomerAccess {

    private final BusinessCustomerRepository customers;
    private final CustomerUserRepository customerUsers;

    /** restricted = false means every customer; otherwise ids lists the visible ones. */
    public record Visibility(boolean restricted, List<Long> ids) {
        /** A never-empty list, safe to bind to an IN clause. */
        public List<Long> queryIds() {
            return ids.isEmpty() ? List.of(-1L) : ids;
        }

        public boolean allows(Long customerId) {
            return !restricted || ids.contains(customerId);
        }
    }

    public Visibility visibility(ProjectContext ctx) {
        if (ctx.has("TICKET_VIEW_ALL") || ctx.has("TICKET_VIEW_GROUP")) {
            return new Visibility(false, List.of());
        }
        return new Visibility(true, customerUsers.customerIdsOf(ctx.projectId(), ctx.userId(), RecordStatus.ACTIVE));
    }

    public BusinessCustomer load(ProjectContext ctx, Long customerId) {
        BusinessCustomer c = customers.findByIdAndProjectId(customerId, ctx.projectId())
                .orElseThrow(() -> ApiException.notFound("Customer"));
        if (!visibility(ctx).allows(c.getId())) {
            throw ApiException.notFound("Customer");
        }
        return c;
    }

    public BusinessCustomer loadActive(ProjectContext ctx, Long customerId) {
        BusinessCustomer c = load(ctx, customerId);
        requireActive(c);
        return c;
    }

    public static void requireActive(BusinessCustomer c) {
        if (c.getStatus() != RecordStatus.ACTIVE) {
            throw new ApiException(ErrorCode.INACTIVE_RESOURCE, "Customer is inactive");
        }
    }
}
