package com.sconex.ticketmanagement.customer;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.common.Pages;
import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.customer.CustomerDtos.*;
import com.sconex.ticketmanagement.membership.ProjectUserRoleRepository;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.ProjectContext;
import com.sconex.ticketmanagement.user.User;
import com.sconex.ticketmanagement.user.UserRepository;
import lombok.RequiredArgsConstructor;

/**
 * Read access to the user linked to a customer, and the user search for support teams. The links themselves
 * are written only by {@link CustomerProvisioningService}.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CustomerUserService {

    static final String SUPPORT_USER_PERMISSION = "TICKET_BE_ASSIGNED";

    private final CustomerUserRepository customerUsers;
    private final CustomerAccess customerAccess;
    private final UserRepository users;
    private final ProjectUserRoleRepository assignments;
    private final AccessService access;

    public List<CustomerUserResponse> list(Long projectId, Long customerId, boolean includeInactive) {
        ProjectContext ctx = access.require(projectId, "CUSTOMER_VIEW");
        BusinessCustomer customer = customerAccess.load(ctx, customerId);
        return forCustomer(projectId, customer.getId(), includeInactive);
    }

    /** Callers must already have verified access to the customer. */
    public List<CustomerUserResponse> forCustomer(Long projectId, Long customerId, boolean includeInactive) {
        List<CustomerUser> rows = includeInactive
                ? customerUsers.findByCustomerIdAndProjectIdOrderById(customerId, projectId)
                : customerUsers.findByCustomerIdAndProjectIdAndStatusOrderById(customerId, projectId,
                        RecordStatus.ACTIVE);
        Map<Long, User> byId = users.findAllById(rows.stream().map(CustomerUser::getUserId).toList()).stream()
                .collect(Collectors.toMap(User::getId, u -> u));
        return rows.stream().map(cu -> response(cu, byId.get(cu.getUserId()))).toList();
    }

    /**
     * Existing users who can be put on a support team in this project. Delegates to the user table through
     * project membership, so project administrators do not need the global USER_MANAGE permission.
     */
    public PageResponse<UserSummary> searchEligible(Long projectId, UserSearchPurpose purpose, String q,
            Pageable pageable) {
        access.require(projectId, "APPLICATION_GROUP_SUPPORT_ADD");
        List<Long> ids = assignments.usersWithPermission(projectId, SUPPORT_USER_PERMISSION);
        Pageable safe = Pages.safe(pageable, Sort.by("fullName"), "id", "username", "fullName", "email");
        if (ids.isEmpty()) {
            return new PageResponse<>(List.of(), safe.getPageNumber(), safe.getPageSize(), 0, 0);
        }
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
        return PageResponse.of(users.searchAmong(ids, like, safe)
                .map(u -> new UserSummary(u.getId(), u.getUsername(), u.getFullName(), u.getEmail())));
    }

    private CustomerUserResponse response(CustomerUser cu, User u) {
        return new CustomerUserResponse(cu.getId(), cu.getCustomerId(), cu.getUserId(), u.getUsername(),
                u.getFullName(), u.getEmail(), u.isActive(), cu.getCustomerUserType(), cu.isPrimary(),
                cu.getStatus(), cu.getCreatedDate(), cu.getUpdatedDate());
    }
}
