package com.sconex.ticketmanagement.appgroup;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.appgroup.AppGroupDtos.*;
import com.sconex.ticketmanagement.audit.AuditService;
import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.common.Pages;
import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.customer.BusinessCustomer;
import com.sconex.ticketmanagement.customer.BusinessCustomerRepository;
import com.sconex.ticketmanagement.customer.CustomerAccess;
import com.sconex.ticketmanagement.customer.CustomerService;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.ProjectContext;
import com.sconex.ticketmanagement.user.User;
import lombok.RequiredArgsConstructor;

/**
 * Project-level application groups, the applications inside them and their assignment to business users
 * (customers). A group is created once and assigned to any number of customers; a customer can have many groups.
 * Group code and name are unique per project. Nothing is deleted: unassigning deactivates the link, and assigning
 * again reactivates the same row. Everything is verified against the project in the URL.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class ApplicationGroupService {

    private final ApplicationGroupRepository groups;
    private final GroupApplicationRepository links;
    private final CustomerApplicationGroupRepository assignments;
    private final ApplicationRepository applications;
    private final SupportMemberRepository supportMembers;
    private final BusinessCustomerRepository customers;
    private final CustomerAccess customerAccess;
    private final CustomerService customerService;
    private final GroupAccess groupAccess;
    private final SupportTeamService supportTeam;
    private final AccessService access;
    private final AuditService audit;
    private final TimeProvider time;

    private static final String CUSTOMER_MANAGE = "APPLICATION_GROUP_CUSTOMER_MANAGE";

    public GroupResponse create(Long projectId, CreateGroupRequest r) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_GROUP_CREATE");
        Set<Long> customerIds = r.customerIds() == null ? Set.of() : r.customerIds();
        if (!customerIds.isEmpty()) {
            // Assigning at creation is still an assignment, so it needs the assignment permission too.
            ctx.require(CUSTOMER_MANAGE);
        }
        String code = r.groupCode().trim().toUpperCase(Locale.ROOT);
        String name = r.groupName().trim();
        requireUnique(projectId, code, name, null);
        List<BusinessCustomer> toAssign = activeCustomers(projectId, customerIds);
        ApplicationGroup g = new ApplicationGroup();
        g.setProjectId(projectId);
        g.setGroupName(name);
        g.setGroupCode(code);
        g.setDescription(blankToNull(r.description()));
        g.setStatus(RecordStatus.ACTIVE);
        g.setCreatedBy(ctx.userId());
        g.setCreatedDate(time.now());
        groups.saveAndFlush(g);
        audit.log("APPLICATION_GROUP_CREATED", "APPLICATION_GROUP", g.getId(), projectId, ctx.userId(),
                code + " " + name);
        for (BusinessCustomer c : toAssign) {
            assign(ctx, g, c);
        }
        return response(ctx, g, customerAccess.visibility(ctx));
    }

    public GroupResponse update(Long projectId, Long groupId, UpdateGroupRequest r) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_GROUP_UPDATE");
        ApplicationGroup g = groupAccess.load(ctx, groupId);
        String code = r.groupCode().trim().toUpperCase(Locale.ROOT);
        String name = r.groupName().trim();
        requireUnique(projectId, code, name, g.getId());
        String before = g.getGroupCode() + " " + g.getGroupName();
        g.setGroupName(name);
        g.setGroupCode(code);
        g.setDescription(blankToNull(r.description()));
        touch(g, ctx);
        groups.saveAndFlush(g);
        audit.log("APPLICATION_GROUP_UPDATED", "APPLICATION_GROUP", groupId, projectId, ctx.userId(),
                before + " -> " + code + " " + name);
        return response(ctx, g, customerAccess.visibility(ctx));
    }

    public GroupResponse setStatus(Long projectId, Long groupId, RecordStatus status) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_GROUP_UPDATE");
        ApplicationGroup g = groupAccess.load(ctx, groupId);
        if (g.getStatus() != status) {
            g.setStatus(status);
            touch(g, ctx);
            groups.saveAndFlush(g);
            audit.log("APPLICATION_GROUP_STATUS_CHANGED", "APPLICATION_GROUP", groupId, projectId, ctx.userId(),
                    status.name());
        }
        return response(ctx, g, customerAccess.visibility(ctx));
    }

    @Transactional(readOnly = true)
    public GroupDetailResponse get(Long projectId, Long groupId) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_GROUP_VIEW");
        ApplicationGroup g = groupAccess.load(ctx, groupId);
        return detail(ctx, g, false);
    }

    /** Project groups; customerId keeps those assigned to that customer. Business users only see their own. */
    @Transactional(readOnly = true)
    public PageResponse<GroupResponse> search(Long projectId, String q, RecordStatus status, Long customerId,
            Pageable pageable) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_GROUP_VIEW");
        Long customer = customerId == null ? null : customerAccess.load(ctx, customerId).getId();
        var visible = customerAccess.visibility(ctx);
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
        return PageResponse.of(groups.search(projectId, like, status, customer, visible.restricted(),
                visible.queryIds(), RecordStatus.ACTIVE,
                Pages.safe(pageable, Sort.by("groupName"), "id", "groupName", "groupCode", "status", "createdDate"))
                .map(g -> response(ctx, g, visible)));
    }

    /** The groups assigned to one business user's customer, same items as the project list. */
    @Transactional(readOnly = true)
    public PageResponse<GroupResponse> listForCustomer(Long projectId, Long customerId, String q,
            RecordStatus status, Pageable pageable) {
        return search(projectId, q, status, customerId, pageable);
    }

    // ---- assignment to business users --------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<GroupCustomerResponse> listCustomers(Long projectId, Long groupId, boolean includeInactive) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_GROUP_VIEW");
        ApplicationGroup g = groupAccess.load(ctx, groupId);
        var visible = customerAccess.visibility(ctx);
        List<CustomerApplicationGroup> rows = (includeInactive
                ? assignments.findByApplicationGroupIdAndProjectIdOrderById(g.getId(), projectId)
                : assignments.findByApplicationGroupIdAndProjectIdAndStatusOrderById(g.getId(), projectId,
                        RecordStatus.ACTIVE))
                .stream().filter(l -> visible.allows(l.getCustomerId())).toList();
        return customerResponses(projectId, rows);
    }

    /** Assigns the group to every listed customer, all-or-nothing. A customer already actively assigned is a 409. */
    public List<GroupCustomerResponse> assignCustomers(Long projectId, Long groupId, AssignCustomersRequest r) {
        ProjectContext ctx = access.require(projectId, CUSTOMER_MANAGE);
        ApplicationGroup g = activeGroup(projectId, groupId);
        List<BusinessCustomer> toAssign = activeCustomers(projectId, r.customerIds());
        List<CustomerApplicationGroup> saved = new ArrayList<>();
        requireNotAssigned(g, toAssign);
        for (BusinessCustomer c : toAssign) {
            saved.add(assign(ctx, g, c));
        }
        return customerResponses(projectId, saved);
    }

    /** Soft unassign: the link becomes INACTIVE. Existing tickets keep their data; new tickets cannot use the group. */
    public void unassignCustomer(Long projectId, Long groupId, Long customerId) {
        ProjectContext ctx = access.require(projectId, CUSTOMER_MANAGE);
        ApplicationGroup g = groups.findByIdAndProjectId(groupId, projectId)
                .orElseThrow(() -> ApiException.notFound("Application group"));
        customers.findByIdAndProjectId(customerId, projectId).orElseThrow(() -> ApiException.notFound("Customer"));
        CustomerApplicationGroup link = assignments.findByApplicationGroupIdAndCustomerId(g.getId(), customerId)
                .filter(l -> projectId.equals(l.getProjectId()))
                .orElseThrow(() -> ApiException.notFound("Group assignment"));
        if (link.getStatus() == RecordStatus.ACTIVE) {
            link.setStatus(RecordStatus.INACTIVE);
            link.setUpdatedBy(ctx.userId());
            link.setUpdatedDate(time.now());
            assignments.saveAndFlush(link);
            audit.log("APPLICATION_GROUP_CUSTOMER_UNASSIGNED", "GROUP_CUSTOMER", link.getId(), projectId,
                    ctx.userId(), "group=" + g.getId() + " customer=" + customerId);
        }
    }

    /** The user-side twin of {@link #assignCustomers}: several existing groups to one business user. */
    public List<GroupResponse> assignGroups(Long projectId, Long customerId, AssignGroupsRequest r) {
        ProjectContext ctx = access.require(projectId, CUSTOMER_MANAGE);
        BusinessCustomer c = customers.findByIdAndProjectId(customerId, projectId)
                .orElseThrow(() -> ApiException.notFound("Customer"));
        CustomerAccess.requireActive(c);
        Map<Long, ApplicationGroup> found = groups.findByProjectIdAndIdIn(projectId, r.groupIds()).stream()
                .collect(Collectors.toMap(ApplicationGroup::getId, g -> g));
        List<ApplicationGroup> toAssign = new ArrayList<>();
        for (Long id : r.groupIds()) {
            ApplicationGroup g = found.get(id);
            if (g == null) {
                throw new ApiException(ErrorCode.NOT_FOUND, "Application group " + id + " not found in this project");
            }
            GroupAccess.requireActive(g);
            toAssign.add(g);
        }
        for (ApplicationGroup g : toAssign) {
            requireNotAssigned(g, List.of(c));
        }
        for (ApplicationGroup g : toAssign) {
            assign(ctx, g, c);
        }
        var visible = customerAccess.visibility(ctx);
        return toAssign.stream().map(g -> response(ctx, g, visible)).toList();
    }

    public void unassignGroup(Long projectId, Long customerId, Long groupId) {
        unassignCustomer(projectId, groupId, customerId);
    }

    private ApplicationGroup activeGroup(Long projectId, Long groupId) {
        ApplicationGroup g = groups.findByIdAndProjectId(groupId, projectId)
                .orElseThrow(() -> ApiException.notFound("Application group"));
        GroupAccess.requireActive(g);
        return g;
    }

    /** Every id must be a customer of this project and ACTIVE; the first problem rejects the whole request. */
    private List<BusinessCustomer> activeCustomers(Long projectId, Set<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<Long, BusinessCustomer> found = customers.findByProjectIdAndIdIn(projectId, ids).stream()
                .collect(Collectors.toMap(BusinessCustomer::getId, c -> c));
        List<BusinessCustomer> out = new ArrayList<>();
        for (Long id : ids) {
            BusinessCustomer c = found.get(id);
            if (c == null) {
                throw new ApiException(ErrorCode.NOT_FOUND, "Customer " + id + " not found in this project");
            }
            CustomerAccess.requireActive(c);
            out.add(c);
        }
        return out;
    }

    private void requireNotAssigned(ApplicationGroup g, List<BusinessCustomer> toAssign) {
        for (BusinessCustomer c : toAssign) {
            boolean active = assignments.findByApplicationGroupIdAndCustomerId(g.getId(), c.getId())
                    .filter(l -> l.getStatus() == RecordStatus.ACTIVE).isPresent();
            if (active) {
                throw new ApiException(ErrorCode.DUPLICATE_RESOURCE, "Group " + g.getGroupCode()
                        + " is already assigned to customer " + c.getCustomerName());
            }
        }
    }

    /** Creates the link, or reactivates the existing one so there is never a second row for the pair. */
    private CustomerApplicationGroup assign(ProjectContext ctx, ApplicationGroup g, BusinessCustomer c) {
        CustomerApplicationGroup link = assignments.findByApplicationGroupIdAndCustomerId(g.getId(), c.getId())
                .orElse(null);
        if (link == null) {
            link = new CustomerApplicationGroup();
            link.setProjectId(g.getProjectId());
            link.setApplicationGroupId(g.getId());
            link.setCustomerId(c.getId());
            link.setCreatedBy(ctx.userId());
            link.setCreatedDate(time.now());
        } else {
            link.setUpdatedBy(ctx.userId());
            link.setUpdatedDate(time.now());
        }
        link.setStatus(RecordStatus.ACTIVE);
        assignments.saveAndFlush(link);
        audit.log("APPLICATION_GROUP_CUSTOMER_ASSIGNED", "GROUP_CUSTOMER", link.getId(), g.getProjectId(),
                ctx.userId(), "group=" + g.getId() + " customer=" + c.getId());
        return link;
    }

    private List<GroupCustomerResponse> customerResponses(Long projectId, List<CustomerApplicationGroup> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> customerIds = rows.stream().map(CustomerApplicationGroup::getCustomerId).distinct().toList();
        Map<Long, BusinessCustomer> byId = customers.findByProjectIdAndIdIn(projectId, customerIds).stream()
                .collect(Collectors.toMap(BusinessCustomer::getId, c -> c));
        Map<Long, User> owners = customerService.ownersOf(customerIds);
        List<GroupCustomerResponse> out = new ArrayList<>();
        for (CustomerApplicationGroup l : rows) {
            BusinessCustomer c = byId.get(l.getCustomerId());
            User u = owners.get(l.getCustomerId());
            out.add(new GroupCustomerResponse(l.getId(), c.getId(), c.getCustomerName(),
                    u == null ? null : u.getId(), u == null ? null : u.getUsername(),
                    u == null ? null : u.getFullName(), c.getContactEmail(), l.getStatus(), l.getCreatedDate()));
        }
        return out;
    }

    // ---- applications within a group ---------------------------------------------------------------

    /** Adds several applications in one transaction; any invalid id or duplicate rejects the whole request. */
    public List<GroupApplicationResponse> addApplications(Long projectId, Long groupId,
            AddApplicationsRequest r) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_GROUP_APPLICATION_MANAGE");
        ApplicationGroup g = groupAccess.loadActive(ctx, groupId);
        Map<Long, Application> found = applications.findByProjectIdAndIdIn(projectId, r.applicationIds()).stream()
                .collect(Collectors.toMap(Application::getId, a -> a));
        for (Long id : r.applicationIds()) {
            Application a = found.get(id);
            if (a == null) {
                throw new ApiException(ErrorCode.NOT_FOUND, "Application " + id + " not found in this project");
            }
            if (a.getStatus() != RecordStatus.ACTIVE) {
                throw new ApiException(ErrorCode.INACTIVE_RESOURCE,
                        "Application " + a.getApplicationCode() + " is inactive");
            }
        }
        List<GroupApplication> saved = new ArrayList<>();
        for (Long id : r.applicationIds()) {
            GroupApplication link = links.findByApplicationGroupIdAndApplicationId(g.getId(), id).orElse(null);
            if (link != null && link.getStatus() == RecordStatus.ACTIVE) {
                throw new ApiException(ErrorCode.DUPLICATE_RESOURCE,
                        "Application " + found.get(id).getApplicationCode() + " is already in this group");
            }
            if (link == null) {
                link = new GroupApplication();
                link.setProjectId(projectId);
                link.setApplicationGroupId(g.getId());
                link.setApplicationId(id);
                link.setCreatedBy(ctx.userId());
                link.setCreatedDate(time.now());
            } else {
                link.setUpdatedBy(ctx.userId());
                link.setUpdatedDate(time.now());
            }
            link.setStatus(RecordStatus.ACTIVE);
            saved.add(links.saveAndFlush(link));
            audit.log("GROUP_APPLICATION_ADDED", "GROUP_APPLICATION", link.getId(), projectId, ctx.userId(),
                    "group=" + g.getId() + " application=" + id);
        }
        return saved.stream().map(l -> applicationResponse(l, found.get(l.getApplicationId()))).toList();
    }

    @Transactional(readOnly = true)
    public List<GroupApplicationResponse> listApplications(Long projectId, Long groupId, boolean includeInactive) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_GROUP_VIEW");
        ApplicationGroup g = groupAccess.load(ctx, groupId);
        return applicationsOf(g, includeInactive);
    }

    public void removeApplication(Long projectId, Long groupId, Long associationId) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_GROUP_APPLICATION_MANAGE");
        ApplicationGroup g = groupAccess.load(ctx, groupId);
        GroupApplication link = links.findByIdAndApplicationGroupIdAndProjectId(associationId, g.getId(), projectId)
                .orElseThrow(() -> ApiException.notFound("Group application association"));
        if (link.getStatus() == RecordStatus.ACTIVE) {
            link.setStatus(RecordStatus.INACTIVE);
            link.setUpdatedBy(ctx.userId());
            link.setUpdatedDate(time.now());
            links.saveAndFlush(link);
            audit.log("GROUP_APPLICATION_REMOVED", "GROUP_APPLICATION", link.getId(), projectId, ctx.userId(),
                    "group=" + g.getId() + " application=" + link.getApplicationId());
        }
    }

    // ---- shared builders ------------------------------------------------------------------------------

    List<GroupApplicationResponse> applicationsOf(ApplicationGroup g, boolean includeInactive) {
        List<GroupApplication> rows = includeInactive
                ? links.findByApplicationGroupIdAndProjectIdOrderById(g.getId(), g.getProjectId())
                : links.findByApplicationGroupIdAndProjectIdAndStatusOrderById(g.getId(), g.getProjectId(),
                        RecordStatus.ACTIVE);
        Map<Long, Application> byId = applications
                .findByProjectIdAndIdIn(g.getProjectId(),
                        rows.stream().map(GroupApplication::getApplicationId).toList())
                .stream().collect(Collectors.toMap(Application::getId, a -> a));
        return rows.stream().map(l -> applicationResponse(l, byId.get(l.getApplicationId()))).toList();
    }

    /** The support team is included only when the caller may view it. */
    GroupDetailResponse detail(ProjectContext ctx, ApplicationGroup g, boolean includeInactive) {
        List<SupportMemberResponse> team = ctx.has("APPLICATION_GROUP_SUPPORT_VIEW")
                ? supportTeam.membersOf(g, includeInactive) : null;
        return new GroupDetailResponse(response(ctx, g, customerAccess.visibility(ctx)),
                applicationsOf(g, includeInactive), team);
    }

    /**
     * customerCount only counts customers the caller may see, so a business user learns nothing about the other
     * users a shared group is assigned to.
     */
    GroupResponse response(ProjectContext ctx, ApplicationGroup g, CustomerAccess.Visibility visible) {
        Long members = ctx.has("APPLICATION_GROUP_SUPPORT_VIEW")
                ? supportMembers.countByApplicationGroupIdAndStatus(g.getId(), RecordStatus.ACTIVE) : null;
        long customerCount = assignments.countActiveCustomers(g.getId(), visible.restricted(), visible.queryIds(),
                RecordStatus.ACTIVE);
        return new GroupResponse(g.getId(), g.getProjectId(), g.getGroupName(), g.getGroupCode(), g.getDescription(),
                g.getStatus(), links.countByApplicationGroupIdAndStatus(g.getId(), RecordStatus.ACTIVE),
                customerCount, members, g.getCreatedDate(), g.getUpdatedDate());
    }

    private GroupApplicationResponse applicationResponse(GroupApplication l, Application a) {
        return new GroupApplicationResponse(l.getId(), l.getApplicationGroupId(), a.getId(), a.getApplicationName(),
                a.getApplicationCode(), a.getStatus(), l.getStatus(), l.getCreatedDate());
    }

    private void requireUnique(Long projectId, String code, String name, Long selfId) {
        boolean codeTaken = selfId == null ? groups.existsByProjectIdAndGroupCodeIgnoreCase(projectId, code)
                : groups.existsByProjectIdAndGroupCodeIgnoreCaseAndIdNot(projectId, code, selfId);
        boolean nameTaken = selfId == null ? groups.existsByProjectIdAndGroupNameIgnoreCase(projectId, name)
                : groups.existsByProjectIdAndGroupNameIgnoreCaseAndIdNot(projectId, name, selfId);
        if (codeTaken) {
            throw new ApiException(ErrorCode.DUPLICATE_RESOURCE, "Group code already exists in this project");
        }
        if (nameTaken) {
            throw new ApiException(ErrorCode.DUPLICATE_RESOURCE, "Group name already exists in this project");
        }
    }

    private void touch(ApplicationGroup g, ProjectContext ctx) {
        g.setUpdatedBy(ctx.userId());
        g.setUpdatedDate(time.now());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
