package com.sconex.ticketmanagement.appgroup;

import java.util.*;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.common.Batches;
import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.customer.BusinessCustomer;
import com.sconex.ticketmanagement.customer.CustomerUser;
import com.sconex.ticketmanagement.customer.CustomerUserRepository;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.ProjectContext;
import lombok.RequiredArgsConstructor;

/**
 * Application group and application choices for the ticket create and edit forms. Open to anyone who may
 * create or edit tickets; it deliberately does not need CUSTOMER_VIEW, APPLICATION_VIEW or
 * APPLICATION_GROUP_VIEW because picking these values is part of raising a ticket.
 *
 * <p>One option per (group, customer) pair: for a business user the groups assigned to their own customer, for
 * TICKET_VIEW_ALL staff every assignment of the project, for TICKET_VIEW_GROUP support staff the assignments of the
 * groups they actively support. Only an ACTIVE group, ACTIVE customer, ACTIVE assignment and ACTIVE applications.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TicketFormOptionsService {

    private static final List<String> TICKET_FORM_PERMISSIONS = List.of("TICKET_CREATE_INCIDENT",
            "TICKET_CREATE_PROBLEM", "TICKET_CREATE_ENHANCEMENT", "TICKET_UPDATE");

    public record ApplicationOption(Long applicationId, String applicationName) {
    }

    public record GroupOption(Long groupId, String groupName, Long customerId, String customerName,
            Long customerUserId, List<ApplicationOption> applications) {
    }

    private final AccessService access;
    private final TicketFormScope scopes;
    private final CustomerApplicationGroupRepository assignments;
    private final CustomerUserRepository customerUsers;
    private final GroupApplicationRepository links;
    private final ApplicationRepository applications;

    public List<GroupOption> applicationOptions(Long projectId) {
        ProjectContext ctx = access.context(projectId);
        if (TICKET_FORM_PERMISSIONS.stream().noneMatch(ctx::has)) {
            throw new ApiException(ErrorCode.ACCESS_DENIED, "Missing permission to create or edit tickets");
        }
        var scope = scopes.of(ctx);
        List<Object[]> pairs = assignments.findActivePairsForTicketForm(projectId, RecordStatus.ACTIVE,
                scope.all(), scope.customerQueryIds(), scope.groupQueryIds());
        if (pairs.isEmpty()) {
            return List.of();
        }

        // The caller's own association per customer; staff who are not customer users get null.
        Map<Long, Long> ownAssociation = new HashMap<>();
        for (CustomerUser cu : customerUsers.findByProjectIdAndUserIdAndStatus(projectId, ctx.userId(),
                RecordStatus.ACTIVE)) {
            ownAssociation.putIfAbsent(cu.getCustomerId(), cu.getId());
        }

        // Only active applications reached through an active group association.
        Map<Long, List<Long>> applicationIdsByGroup = new HashMap<>();
        Batches.load(pairs.stream().map(p -> ((ApplicationGroup) p[0]).getId()).distinct().toList(),
                ids -> links.findByApplicationGroupIdInAndStatus(ids, RecordStatus.ACTIVE))
                .forEach(l -> applicationIdsByGroup.computeIfAbsent(l.getApplicationGroupId(), k -> new ArrayList<>())
                        .add(l.getApplicationId()));
        Map<Long, Application> activeApplications = Batches
                .load(applicationIdsByGroup.values().stream().flatMap(List::stream).distinct().toList(),
                        ids -> applications.findByProjectIdAndIdIn(projectId, ids))
                .stream().filter(a -> a.getStatus() == RecordStatus.ACTIVE)
                .collect(Collectors.toMap(Application::getId, a -> a));

        List<GroupOption> out = new ArrayList<>();
        for (Object[] pair : pairs) {
            ApplicationGroup g = (ApplicationGroup) pair[0];
            BusinessCustomer customer = (BusinessCustomer) pair[1];
            List<ApplicationOption> options = applicationIdsByGroup.getOrDefault(g.getId(), List.of()).stream()
                    .map(activeApplications::get).filter(Objects::nonNull)
                    .sorted(Comparator.comparing(Application::getApplicationName, String.CASE_INSENSITIVE_ORDER)
                            .thenComparing(Application::getId))
                    .map(a -> new ApplicationOption(a.getId(), a.getApplicationName())).toList();
            out.add(new GroupOption(g.getId(), g.getGroupName(), customer.getId(), customer.getCustomerName(),
                    ownAssociation.get(customer.getId()), options));
        }
        return out;
    }
}
