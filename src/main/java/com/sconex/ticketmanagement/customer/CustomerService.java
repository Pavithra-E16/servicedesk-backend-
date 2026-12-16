package com.sconex.ticketmanagement.customer;

import java.util.*;
import java.util.stream.Collectors;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.appgroup.CustomerApplicationGroupRepository;
import com.sconex.ticketmanagement.audit.AuditService;
import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.common.Pages;
import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.customer.CustomerDtos.*;
import com.sconex.ticketmanagement.role.Role;
import com.sconex.ticketmanagement.role.RoleRepository;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.ProjectContext;
import com.sconex.ticketmanagement.user.User;
import com.sconex.ticketmanagement.user.UserRepository;
import lombok.RequiredArgsConstructor;

/**
 * Customers are the business users of a project and appear automatically (see
 * {@link CustomerProvisioningService}); nobody creates or deletes them by hand. What can still be edited is
 * the description, phone and address.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class CustomerService {

    private final BusinessCustomerRepository customers;
    private final CustomerUserRepository customerUsers;
    private final CustomerAccess customerAccess;
    private final CustomerApplicationGroupRepository groups;
    private final UserRepository users;
    private final RoleRepository roles;
    private final AccessService access;
    private final AuditService audit;
    private final TimeProvider time;

    public CustomerResponse update(Long projectId, Long customerId, UpdateCustomerRequest r) {
        ProjectContext ctx = access.require(projectId, "CUSTOMER_UPDATE");
        BusinessCustomer c = customerAccess.load(ctx, customerId);
        apply(c, r.description(), r.contactPhone(), r.address());
        c.setUpdatedBy(ctx.userId());
        c.setUpdatedDate(time.now());
        customers.saveAndFlush(c);
        audit.log("CUSTOMER_UPDATED", "CUSTOMER", customerId, projectId, ctx.userId(), c.getCustomerName());
        return respond(c);
    }

    @Transactional(readOnly = true)
    public CustomerResponse get(Long projectId, Long customerId) {
        ProjectContext ctx = access.require(projectId, "CUSTOMER_VIEW");
        return respond(customerAccess.load(ctx, customerId));
    }

    @Transactional(readOnly = true)
    public PageResponse<CustomerResponse> search(Long projectId, String q, RecordStatus status, Pageable pageable) {
        ProjectContext ctx = access.require(projectId, "CUSTOMER_VIEW");
        var visible = customerAccess.visibility(ctx);
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
        Pageable safe = Pages.safe(pageable, Sort.by("customerName"), "id", "customerName", "customerCode",
                "contactEmail", "username", "status", "createdDate");
        Long roleId = roles.findByCode(CustomerProvisioningService.BUSINESS_USER_ROLE).map(Role::getId).orElse(-1L);
        var page = customers.search(projectId, roleId, like, status, visible.restricted(), visible.queryIds(), safe);
        List<CustomerResponse> content = respond(projectId, page.getContent());
        return new PageResponse<>(content, page.getNumber(), page.getSize(), page.getTotalElements(),
                page.getTotalPages());
    }

    /** The business user each customer stands for (an active primary link first, then any active, then oldest). */
    @Transactional(readOnly = true)
    public Map<Long, User> ownersOf(Collection<Long> customerIds) {
        if (customerIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, CustomerUser> owner = new HashMap<>();
        for (CustomerUser cu : customerUsers.findByCustomerIdIn(customerIds)) {
            owner.merge(cu.getCustomerId(), cu, CustomerService::betterOwner);
        }
        Map<Long, User> userById = users.findAllById(owner.values().stream().map(CustomerUser::getUserId).toList())
                .stream().collect(Collectors.toMap(User::getId, u -> u));
        Map<Long, User> out = new HashMap<>();
        owner.forEach((customerId, cu) -> out.put(customerId, userById.get(cu.getUserId())));
        return out;
    }

    /** One customer with its business user and its group and application counts. */
    @Transactional(readOnly = true)
    public CustomerResponse respond(BusinessCustomer c) {
        return respond(c.getProjectId(), List.of(c)).getFirst();
    }

    private List<CustomerResponse> respond(Long projectId, List<BusinessCustomer> list) {
        if (list.isEmpty()) {
            return List.of();
        }
        List<Long> ids = list.stream().map(BusinessCustomer::getId).toList();
        Map<Long, User> owners = ownersOf(ids);
        Map<Long, Long> groupCounts = counts(groups.activeGroupCounts(projectId, ids, RecordStatus.ACTIVE));
        Map<Long, Long> applicationCounts = counts(
                groups.activeApplicationCounts(projectId, ids, RecordStatus.ACTIVE));
        return list.stream().map(c -> {
            User u = owners.get(c.getId());
            return new CustomerResponse(c.getId(), c.getProjectId(), c.getCustomerName(), c.getCustomerCode(),
                    c.getDescription(), c.getContactEmail(), c.getContactPhone(), c.getAddress(), c.getStatus(),
                    c.getCreatedBy(), c.getCreatedDate(), c.getUpdatedBy(), c.getUpdatedDate(),
                    u == null ? null : u.getId(), u == null ? null : u.getUsername(),
                    u == null ? null : u.getFullName(), groupCounts.getOrDefault(c.getId(), 0L),
                    applicationCounts.getOrDefault(c.getId(), 0L));
        }).toList();
    }

    /** The user a customer stands for: an active primary link first, then any active one, then the oldest. */
    private static CustomerUser betterOwner(CustomerUser a, CustomerUser b) {
        return Comparator.<CustomerUser>comparingInt(cu -> cu.getStatus() == RecordStatus.ACTIVE ? 0 : 1)
                .thenComparingInt(cu -> cu.isPrimary() ? 0 : 1).thenComparing(CustomerUser::getId)
                .compare(a, b) <= 0 ? a : b;
    }

    private static Map<Long, Long> counts(List<Object[]> rows) {
        Map<Long, Long> out = new HashMap<>();
        rows.forEach(r -> out.put(((Number) r[0]).longValue(), ((Number) r[1]).longValue()));
        return out;
    }

    private void apply(BusinessCustomer c, String description, String phone, String address) {
        c.setDescription(blankToNull(description));
        c.setContactPhone(blankToNull(phone));
        c.setAddress(blankToNull(address));
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
