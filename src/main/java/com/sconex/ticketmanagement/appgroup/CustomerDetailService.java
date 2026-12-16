package com.sconex.ticketmanagement.appgroup;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.appgroup.AppGroupDtos.*;
import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.customer.BusinessCustomer;
import com.sconex.ticketmanagement.customer.CustomerAccess;
import com.sconex.ticketmanagement.customer.CustomerDtos.CustomerResponse;
import com.sconex.ticketmanagement.customer.CustomerDtos.CustomerUserResponse;
import com.sconex.ticketmanagement.customer.CustomerService;
import com.sconex.ticketmanagement.customer.CustomerUserRepository;
import com.sconex.ticketmanagement.customer.CustomerUserService;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.ProjectContext;
import lombok.RequiredArgsConstructor;

/** The whole tree under a customer: users, the groups assigned to it, each group's applications and support team. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CustomerDetailService {

    private final CustomerAccess customerAccess;
    private final CustomerUserService customerUsers;
    private final CustomerService customerService;
    private final CustomerUserRepository customerUserRepository;
    private final ApplicationGroupRepository groups;
    private final ApplicationGroupService groupService;
    private final AccessService access;

    public CustomerDetailResponse get(Long projectId, Long customerId) {
        ProjectContext ctx = access.require(projectId, "CUSTOMER_VIEW");
        BusinessCustomer c = customerAccess.load(ctx, customerId);
        List<ApplicationGroup> all = groups.findAssignedToCustomer(projectId, c.getId(), RecordStatus.ACTIVE);
        List<GroupDetailResponse> tree = ctx.has("APPLICATION_GROUP_VIEW")
                ? all.stream().map(g -> groupService.detail(ctx, g, false)).toList()
                : List.of();
        CustomerCounts counts = new CustomerCounts(
                customerUserRepository.countByCustomerIdAndStatus(c.getId(), RecordStatus.ACTIVE), all.size(),
                all.stream().filter(g -> g.getStatus() == RecordStatus.ACTIVE).count());
        CustomerResponse customer = customerService.respond(c);
        List<CustomerUserResponse> links = customerUsers.forCustomer(projectId, c.getId(), true);
        CustomerUserResponse owner = links.stream().filter(u -> u.userId().equals(customer.userId())).findFirst()
                .orElse(null);
        List<CustomerUserResponse> active = links.stream().filter(u -> u.status() == RecordStatus.ACTIVE).toList();
        return new CustomerDetailResponse(customer, owner, active, tree, counts);
    }
}
