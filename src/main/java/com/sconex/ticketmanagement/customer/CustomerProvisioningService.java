package com.sconex.ticketmanagement.customer;

import java.util.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.audit.AuditService;
import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.membership.AssignmentStatus;
import com.sconex.ticketmanagement.membership.ProjectUserRole;
import com.sconex.ticketmanagement.membership.ProjectUserRoleRepository;
import com.sconex.ticketmanagement.role.Role;
import com.sconex.ticketmanagement.role.RoleRepository;
import com.sconex.ticketmanagement.security.CurrentUser;
import com.sconex.ticketmanagement.user.User;
import com.sconex.ticketmanagement.user.UserRepository;
import lombok.RequiredArgsConstructor;

/**
 * Customers are business users. A user who holds the BUSINESS_USER role in a project, and is an active user,
 * is a customer of that project: this service creates the customer and its user link when the role is bound,
 * deactivates both when the role is removed or the user is deactivated, and keeps the customer's name and
 * contact email in step with the user. Nothing is ever deleted, so groups, applications, support teams and
 * tickets that point at a customer keep working.
 *
 * <p>A customer inherited from the manual era may have several users. Such a customer is never renamed, and
 * it only becomes INACTIVE once none of its users holds the role any more.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class CustomerProvisioningService {

    public static final String BUSINESS_USER_ROLE = "BUSINESS_USER";

    private static final int NAME_MAX = 150;
    private static final int CODE_STEM_MAX = 24;

    private final BusinessCustomerRepository customers;
    private final CustomerUserRepository customerUsers;
    private final UserRepository users;
    private final RoleRepository roles;
    private final ProjectUserRoleRepository assignments;
    private final AuditService audit;
    private final CurrentUser currentUser;
    private final TimeProvider time;

    /** Reconciles one user in one project with the BUSINESS_USER role. Call after any role or membership change. */
    public void syncUserInProject(Long projectId, Long userId) {
        if (projectId == null || userId == null) {
            return;
        }
        User user = users.findById(userId).orElse(null);
        if (user == null) {
            return;
        }
        Role role = roles.findByCode(BUSINESS_USER_ROLE).orElse(null);
        boolean holds = role != null && user.isActive() && assignments.findByProjectIdAndUserId(projectId, userId)
                .stream().anyMatch(a -> a.getStatus() == AssignmentStatus.ACTIVE
                        && role.getId().equals(a.getRoleId()));
        List<CustomerUser> links = new ArrayList<>(customerUsers.findByProjectIdAndUserId(projectId, userId));
        links.sort(Comparator.comparing(CustomerUser::getId));
        if (holds) {
            activate(projectId, user, links);
        } else {
            deactivate(projectId, user, links);
        }
    }

    /** Reconciles a user in every project they hold or held the role in. Call after the user changes. */
    public void syncUser(Long userId) {
        Set<Long> projectIds = new TreeSet<>();
        customerUsers.findByUserId(userId).forEach(cu -> projectIds.add(cu.getProjectId()));
        assignments.findByUserIdAndStatus(userId, AssignmentStatus.ACTIVE).stream()
                .map(ProjectUserRole::getProjectId).filter(Objects::nonNull).forEach(projectIds::add);
        projectIds.forEach(p -> syncUserInProject(p, userId));
    }

    private void activate(Long projectId, User user, List<CustomerUser> links) {
        if (links.isEmpty()) {
            create(projectId, user);
            return;
        }
        // The user's own customer: every active link stays; with none active, reuse the oldest link.
        if (links.stream().noneMatch(l -> l.getStatus() == RecordStatus.ACTIVE)) {
            CustomerUser first = links.getFirst();
            first.setStatus(RecordStatus.ACTIVE);
            first.setPrimary(true);
            stamp(first, user.getId());
            customerUsers.saveAndFlush(first);
            audit.log("CUSTOMER_USER_AUTO_ACTIVATED", "CUSTOMER_USER", first.getId(), projectId, actor(user),
                    "customer=" + first.getCustomerId() + " user=" + user.getId());
        }
        for (CustomerUser link : links) {
            if (link.getStatus() != RecordStatus.ACTIVE) {
                continue;
            }
            BusinessCustomer c = customers.findByIdAndProjectId(link.getCustomerId(), projectId).orElse(null);
            if (c == null) {
                continue;
            }
            if (c.getStatus() != RecordStatus.ACTIVE) {
                c.setStatus(RecordStatus.ACTIVE);
                stamp(c, user.getId());
                audit.log("CUSTOMER_AUTO_ACTIVATED", "CUSTOMER", c.getId(), projectId, actor(user),
                        "user=" + user.getId());
            }
            followUser(c, user);
            customers.saveAndFlush(c);
        }
    }

    private void deactivate(Long projectId, User user, List<CustomerUser> links) {
        for (CustomerUser link : links) {
            if (link.getStatus() == RecordStatus.ACTIVE) {
                link.setStatus(RecordStatus.INACTIVE);
                link.setPrimary(false);
                stamp(link, user.getId());
                customerUsers.saveAndFlush(link);
                audit.log("CUSTOMER_USER_AUTO_DEACTIVATED", "CUSTOMER_USER", link.getId(), projectId, actor(user),
                        "customer=" + link.getCustomerId() + " user=" + user.getId());
            }
            BusinessCustomer c = customers.findByIdAndProjectId(link.getCustomerId(), projectId).orElse(null);
            if (c == null) {
                continue;
            }
            if (c.getStatus() == RecordStatus.ACTIVE
                    && customerUsers.countByCustomerIdAndStatus(c.getId(), RecordStatus.ACTIVE) == 0) {
                c.setStatus(RecordStatus.INACTIVE);
                stamp(c, user.getId());
                audit.log("CUSTOMER_AUTO_DEACTIVATED", "CUSTOMER", c.getId(), projectId, actor(user),
                        "user=" + user.getId());
            }
            followUser(c, user);
            customers.saveAndFlush(c);
        }
    }

    private void create(Long projectId, User user) {
        BusinessCustomer c = new BusinessCustomer();
        c.setProjectId(projectId);
        c.setCustomerName(uniqueName(projectId, user, null));
        c.setCustomerCode(uniqueCode(projectId, user));
        c.setContactEmail(user.getEmail());
        c.setStatus(RecordStatus.ACTIVE);
        c.setCreatedBy(actor(user));
        c.setCreatedDate(time.now());
        customers.saveAndFlush(c);

        CustomerUser link = new CustomerUser();
        link.setProjectId(projectId);
        link.setCustomerId(c.getId());
        link.setUserId(user.getId());
        link.setPrimary(true);
        link.setStatus(RecordStatus.ACTIVE);
        link.setCreatedBy(actor(user));
        link.setCreatedDate(time.now());
        customerUsers.saveAndFlush(link);
        audit.log("CUSTOMER_AUTO_CREATED", "CUSTOMER", c.getId(), projectId, actor(user),
                c.getCustomerCode() + " " + c.getCustomerName() + " user=" + user.getId());
    }

    /** Name and contact email follow the user, unless the customer is shared by several users. */
    private void followUser(BusinessCustomer c, User user) {
        if (customerUsers.countByCustomerId(c.getId()) != 1) {
            return;
        }
        String name = uniqueName(c.getProjectId(), user, c.getId());
        boolean changed = false;
        if (!name.equals(c.getCustomerName())) {
            c.setCustomerName(name);
            changed = true;
        }
        if (!Objects.equals(user.getEmail(), c.getContactEmail())) {
            c.setContactEmail(user.getEmail());
            changed = true;
        }
        if (changed) {
            stamp(c, user.getId());
            audit.log("CUSTOMER_AUTO_SYNCED", "CUSTOMER", c.getId(), c.getProjectId(), actor(user),
                    name + " " + user.getEmail());
        }
    }

    /** The full name, made unique within the project (names are unique case-insensitively). */
    private String uniqueName(Long projectId, User user, Long selfId) {
        String base = trim(user.getFullName().trim(), NAME_MAX);
        if (nameFree(projectId, base, selfId)) {
            return base;
        }
        String withEmail = trim(base + " (" + user.getEmail() + ")", NAME_MAX);
        if (nameFree(projectId, withEmail, selfId)) {
            return withEmail;
        }
        return trim(base, NAME_MAX - 12) + " #" + user.getId();
    }

    private boolean nameFree(Long projectId, String name, Long selfId) {
        return selfId == null ? !customers.existsByProjectIdAndCustomerNameIgnoreCase(projectId, name)
                : !customers.existsByProjectIdAndCustomerNameIgnoreCaseAndIdNot(projectId, name, selfId);
    }

    /** A code from the username (the part before the @), unique within the project. */
    private String uniqueCode(Long projectId, User user) {
        String local = user.getUsername() == null ? "" : user.getUsername();
        int at = local.indexOf('@');
        String stem = (at > 0 ? local.substring(0, at) : local).toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9._-]", "-");
        if (stem.length() < 2) {
            stem = "BU-" + user.getId();
        }
        stem = trim(stem, CODE_STEM_MAX);
        String candidate = stem;
        for (int n = 2; customers.existsByProjectIdAndCustomerCodeIgnoreCase(projectId, candidate); n++) {
            candidate = stem + "-" + n;
        }
        return candidate;
    }

    private Long actor(User user) {
        try {
            return currentUser.id();
        } catch (ApiException e) {
            return user.getId();
        }
    }

    private void stamp(BusinessCustomer c, Long fallback) {
        c.setUpdatedBy(actorOr(fallback));
        c.setUpdatedDate(time.now());
    }

    private void stamp(CustomerUser cu, Long fallback) {
        cu.setUpdatedBy(actorOr(fallback));
        cu.setUpdatedDate(time.now());
    }

    private Long actorOr(Long fallback) {
        try {
            return currentUser.id();
        } catch (ApiException e) {
            return fallback;
        }
    }

    private static String trim(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
