package com.sconex.ticketmanagement.appgroup;

import java.util.List;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.appgroup.AppGroupDtos.SupportMemberResponse;
import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.customer.BusinessCustomer;
import com.sconex.ticketmanagement.customer.BusinessCustomerRepository;
import com.sconex.ticketmanagement.customer.CustomerUser;
import com.sconex.ticketmanagement.customer.CustomerUserRepository;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.security.ProjectContext;
import com.sconex.ticketmanagement.ticket.common.Ticket;
import com.sconex.ticketmanagement.ticket.common.TicketDtos.CustomerContext;
import com.sconex.ticketmanagement.ticket.common.TicketDtos.CustomerContextView;
import com.sconex.ticketmanagement.user.User;
import com.sconex.ticketmanagement.user.UserRepository;
import lombok.RequiredArgsConstructor;

/**
 * The optional customer / application group / application / customer-user classification of a ticket.
 * Every id is checked on the server against the ticket's project, the groups the caller may use and the
 * relations (the group is ACTIVELY assigned to the customer, the application is in the group, the customer user
 * belongs to the customer). A ticket without any of these fields never reaches this code.
 */
@Component
@RequiredArgsConstructor
public class TicketCustomerLinks {

    public static final CustomerContext NONE = new CustomerContext(null, null, null, null);

    private final BusinessCustomerRepository customers;
    private final CustomerUserRepository customerUsers;
    private final ApplicationGroupRepository groups;
    private final CustomerApplicationGroupRepository assignments;
    private final ApplicationRepository applications;
    private final GroupApplicationRepository links;
    private final SupportTeamService supportTeam;
    private final TicketFormScope scopes;
    private final UserRepository users;

    public static boolean isEmpty(CustomerContext c) {
        return c == null || (c.customerId() == null && c.applicationGroupId() == null && c.applicationId() == null
                && c.customerUserId() == null);
    }

    /**
     * Validates the request and returns the complete, consistent context. No customer or application permission
     * is needed: what counts is the relationship between the ids and whether the caller may use the customer or
     * group ({@link TicketFormScope}). A missing customerId is derived from the group when exactly one customer can
     * be meant; a missing customerUserId is filled from the caller's own association with the customer.
     */
    @Transactional(readOnly = true)
    public CustomerContext resolve(ProjectContext ctx, CustomerContext in) {
        if (isEmpty(in)) {
            return NONE;
        }
        var scope = scopes.of(ctx);
        Long projectId = ctx.projectId();
        Long customerId = in.customerId();
        ApplicationGroup group = null;
        if (in.applicationGroupId() != null) {
            group = groups.findByIdAndProjectId(in.applicationGroupId(), projectId)
                    .filter(scope::allowsGroup)
                    .orElseThrow(() -> invalid("Application group does not exist in this project"));
            GroupAccess.requireActive(group);
            if (customerId == null) {
                customerId = customerOfGroup(scope, group, projectId);
            } else {
                requireAssigned(scope, group, customerId);
            }
        }
        if (customerId == null) {
            throw invalid("customerId or applicationGroupId is required");
        }
        final Long wantedCustomerId = customerId;
        final boolean viaGroup = group != null;
        BusinessCustomer customer = customers.findByIdAndProjectId(wantedCustomerId, projectId)
                .filter(c -> viaGroup || scope.allowsCustomer(c.getId()))
                .orElseThrow(() -> invalid("Customer does not exist in this project"));
        com.sconex.ticketmanagement.customer.CustomerAccess.requireActive(customer);

        if (in.applicationId() != null) {
            if (group == null) {
                throw invalid("applicationGroupId is required with applicationId");
            }
            boolean inGroup = links.findByApplicationGroupIdAndApplicationId(group.getId(), in.applicationId())
                    .filter(l -> l.getStatus() == RecordStatus.ACTIVE).isPresent();
            boolean active = applications.findByIdAndProjectId(in.applicationId(), projectId)
                    .filter(a -> a.getStatus() == RecordStatus.ACTIVE).isPresent();
            if (!inGroup || !active) {
                throw invalid("Application is not an active application of the group");
            }
        }
        Long customerUserId = in.customerUserId();
        if (customerUserId != null) {
            customerUsers.findByIdAndCustomerIdAndProjectId(customerUserId, customer.getId(), projectId)
                    .filter(cu -> cu.getStatus() == RecordStatus.ACTIVE)
                    .orElseThrow(() -> invalid("Customer user is not an active user of the customer"));
        } else {
            customerUserId = customerUsers.findByCustomerIdAndUserId(customer.getId(), ctx.userId())
                    .filter(cu -> cu.getStatus() == RecordStatus.ACTIVE && projectId.equals(cu.getProjectId()))
                    .map(CustomerUser::getId).orElse(null);
        }
        return new CustomerContext(customer.getId(), in.applicationGroupId(), in.applicationId(), customerUserId);
    }

    /** The pair must be an ACTIVE assignment, and the caller must be allowed to raise tickets for that customer. */
    private void requireAssigned(TicketFormScope.Scope scope, ApplicationGroup group, Long customerId) {
        boolean assigned = assignments.findByApplicationGroupIdAndCustomerId(group.getId(), customerId)
                .filter(l -> l.getStatus() == RecordStatus.ACTIVE && group.getProjectId().equals(l.getProjectId()))
                .isPresent();
        if (!assigned || !scope.allowsCustomerForGroup(group.getId(), customerId)) {
            throw invalid("Application group is not assigned to the customer");
        }
    }

    /**
     * A group can be assigned to many customers, so a missing customerId is only derived when it is unambiguous:
     * exactly one customer the caller may use through this group. Whether that customer is ACTIVE is checked by the
     * caller, so an inactive customer still answers 409 as before.
     */
    private Long customerOfGroup(TicketFormScope.Scope scope, ApplicationGroup group, Long projectId) {
        List<Long> candidates = assignments
                .findByApplicationGroupIdAndProjectIdAndStatusOrderById(group.getId(), projectId, RecordStatus.ACTIVE)
                .stream().map(CustomerApplicationGroup::getCustomerId)
                .filter(id -> scope.allowsCustomerForGroup(group.getId(), id)).toList();
        if (candidates.size() != 1) {
            throw invalid(candidates.isEmpty() ? "Application group is not assigned to any customer you can use"
                    : "customerId is required: the application group is assigned to several customers");
        }
        return candidates.getFirst();
    }

    @Transactional(readOnly = true)
    public CustomerContextView describe(Ticket t) {
        if (t.getCustomerId() == null && t.getApplicationGroupId() == null && t.getApplicationId() == null
                && t.getCustomerUserId() == null) {
            return null;
        }
        Long pid = t.getProjectId();
        String customerName = t.getCustomerId() == null ? null
                : customers.findByIdAndProjectId(t.getCustomerId(), pid).map(BusinessCustomer::getCustomerName)
                        .orElse(null);
        String groupName = t.getApplicationGroupId() == null ? null
                : groups.findByIdAndProjectId(t.getApplicationGroupId(), pid).map(ApplicationGroup::getGroupName)
                        .orElse(null);
        String applicationName = t.getApplicationId() == null ? null
                : applications.findByIdAndProjectId(t.getApplicationId(), pid).map(Application::getApplicationName)
                        .orElse(null);
        Long customerUserLoginId = null;
        String customerUserName = null;
        if (t.getCustomerUserId() != null) {
            CustomerUser cu = customerUsers.findByIdAndProjectId(t.getCustomerUserId(), pid).orElse(null);
            if (cu != null) {
                customerUserLoginId = cu.getUserId();
                customerUserName = users.findById(cu.getUserId()).map(User::getFullName).orElse(null);
            }
        }
        return new CustomerContextView(t.getCustomerId(), customerName, t.getApplicationGroupId(), groupName,
                t.getApplicationId(), applicationName, t.getCustomerUserId(), customerUserLoginId,
                customerUserName);
    }

    /** The active support team of the ticket's group, empty when the ticket has no group. */
    @Transactional(readOnly = true)
    public List<SupportMemberResponse> supportTeam(ProjectContext ctx, Ticket t) {
        ctx.require("APPLICATION_GROUP_SUPPORT_VIEW");
        if (t.getApplicationGroupId() == null) {
            return List.of();
        }
        return groups.findByIdAndProjectId(t.getApplicationGroupId(), t.getProjectId())
                .map(g -> supportTeam.membersOf(g, false)).orElse(List.of());
    }

    private static ApiException invalid(String message) {
        return new ApiException(ErrorCode.VALIDATION_FAILED, message);
    }
}
