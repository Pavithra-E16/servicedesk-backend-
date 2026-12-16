package com.sconex.ticketmanagement.appgroup;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.appgroup.AppGroupDtos.*;
import com.sconex.ticketmanagement.audit.AuditService;
import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.customer.CustomerAccess;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.ProjectContext;
import com.sconex.ticketmanagement.user.User;
import com.sconex.ticketmanagement.user.UserRepository;
import lombok.RequiredArgsConstructor;

/**
 * Each application group has its own support team. Membership rows are per (group, user), so the same
 * developer can sit on many groups and changing one group never touches another.
 *
 * Business rules: members must be existing, active users holding TICKET_BE_ASSIGNED through a role in this
 * project (the Phase 1 developer rule); a group has at most one active SUPPORT_LEAD (also enforced by a
 * unique index); a group without a lead is allowed; making someone lead demotes the current lead in the
 * same transaction. Removal deactivates the row; re-adding reactivates it.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class SupportTeamService {

    private static final String SUPPORT_ELIGIBILITY = "TICKET_BE_ASSIGNED";

    private final SupportMemberRepository members;
    private final ApplicationGroupRepository groups;
    private final CustomerApplicationGroupRepository assignments;
    private final UserRepository users;
    private final GroupAccess groupAccess;
    private final CustomerAccess customerAccess;
    private final AccessService access;
    private final AuditService audit;
    private final TimeProvider time;

    /** Validates every requested user first; any problem fails the whole request and nothing is saved. */
    public List<SupportMemberResponse> add(Long projectId, Long groupId, AddSupportMembersRequest r) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_GROUP_SUPPORT_ADD");
        ApplicationGroup g = groupAccess.loadActive(ctx, groupId);

        Set<Long> seen = new HashSet<>();
        int leadsRequested = 0;
        for (SupportMemberInput in : r.members()) {
            if (!seen.add(in.userId())) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "User " + in.userId() + " is listed twice");
            }
            if (role(in) == SupportRole.SUPPORT_LEAD) {
                leadsRequested++;
            }
        }
        if (leadsRequested > 1) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Only one support lead is allowed per group");
        }
        if (leadsRequested == 1 && activeLead(g).isPresent()) {
            throw new ApiException(ErrorCode.DUPLICATE_RESOURCE,
                    "The group already has a support lead; change the lead by updating a member's role");
        }
        Map<Long, User> byId = users.findAllById(seen).stream().collect(Collectors.toMap(User::getId, u -> u));
        for (SupportMemberInput in : r.members()) {
            User u = byId.get(in.userId());
            if (u == null) {
                throw new ApiException(ErrorCode.NOT_FOUND, "User " + in.userId() + " not found");
            }
            requireEligible(projectId, u);
            SupportMember existing = members.findByApplicationGroupIdAndSupportUserId(g.getId(), u.getId())
                    .orElse(null);
            if (existing != null && existing.getStatus() == RecordStatus.ACTIVE) {
                throw new ApiException(ErrorCode.DUPLICATE_RESOURCE,
                        "User " + u.getUsername() + " is already on this group's support team");
            }
        }

        List<SupportMember> saved = new ArrayList<>();
        for (SupportMemberInput in : r.members()) {
            SupportMember m = members.findByApplicationGroupIdAndSupportUserId(g.getId(), in.userId()).orElse(null);
            boolean reactivated = m != null;
            if (m == null) {
                m = new SupportMember();
                m.setProjectId(projectId);
                m.setApplicationGroupId(g.getId());
                m.setSupportUserId(in.userId());
                m.setAddedBy(ctx.userId());
                m.setAddedDate(time.now());
            } else {
                m.setUpdatedBy(ctx.userId());
                m.setUpdatedDate(time.now());
            }
            m.setStatus(RecordStatus.ACTIVE);
            m.setSupportRole(role(in));
            saved.add(members.saveAndFlush(m));
            audit.log(reactivated ? "SUPPORT_MEMBER_REACTIVATED" : "SUPPORT_MEMBER_ADDED", "SUPPORT_MEMBER",
                    m.getId(), projectId, ctx.userId(),
                    "group=" + g.getId() + " user=" + in.userId() + " role=" + m.getSupportRole());
        }
        return responses(saved);
    }

    @Transactional(readOnly = true)
    public List<SupportMemberResponse> list(Long projectId, Long groupId, boolean includeInactive) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_GROUP_SUPPORT_VIEW");
        return membersOf(groupAccess.load(ctx, groupId), includeInactive);
    }

    /** Changing a member to SUPPORT_LEAD atomically demotes the current lead. */
    public SupportMemberResponse updateRole(Long projectId, Long groupId, Long memberId,
            UpdateSupportMemberRequest r) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_GROUP_SUPPORT_UPDATE");
        ApplicationGroup g = groupAccess.load(ctx, groupId);
        SupportMember m = member(g, memberId);
        if (m.getStatus() != RecordStatus.ACTIVE) {
            throw new ApiException(ErrorCode.INACTIVE_RESOURCE, "The membership is inactive; add the user again");
        }
        SupportRole before = m.getSupportRole();
        if (before != r.supportRole()) {
            if (r.supportRole() == SupportRole.SUPPORT_LEAD) {
                activeLead(g).filter(lead -> !lead.getId().equals(m.getId())).ifPresent(lead -> {
                    lead.setSupportRole(SupportRole.SUPPORT_MEMBER);
                    stamp(lead, ctx);
                    members.saveAndFlush(lead);
                    audit.log("SUPPORT_LEAD_DEMOTED", "SUPPORT_MEMBER", lead.getId(), projectId, ctx.userId(),
                            "group=" + g.getId() + " user=" + lead.getSupportUserId());
                });
            }
            m.setSupportRole(r.supportRole());
            stamp(m, ctx);
            members.saveAndFlush(m);
            audit.log(r.supportRole() == SupportRole.SUPPORT_LEAD ? "SUPPORT_LEAD_CHANGED" : "SUPPORT_ROLE_CHANGED",
                    "SUPPORT_MEMBER", m.getId(), projectId, ctx.userId(),
                    "group=" + g.getId() + " user=" + m.getSupportUserId() + " " + before + " -> "
                            + r.supportRole());
        }
        return responses(List.of(m)).getFirst();
    }

    /** Deactivates this membership only; the user stays on every other group's team. */
    public void remove(Long projectId, Long groupId, Long memberId) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_GROUP_SUPPORT_REMOVE");
        ApplicationGroup g = groupAccess.load(ctx, groupId);
        SupportMember m = member(g, memberId);
        if (m.getStatus() == RecordStatus.ACTIVE) {
            m.setStatus(RecordStatus.INACTIVE);
            stamp(m, ctx);
            members.saveAndFlush(m);
            audit.log("SUPPORT_MEMBER_REMOVED", "SUPPORT_MEMBER", m.getId(), projectId, ctx.userId(),
                    "group=" + g.getId() + " user=" + m.getSupportUserId() + " role=" + m.getSupportRole());
        }
    }

    /**
     * All groups a support user is on in this project, limited to the groups the caller can see. A group's support
     * team serves every customer the group is assigned to, so the assignment names the group only.
     */
    @Transactional(readOnly = true)
    public List<SupportAssignmentResponse> assignmentsOf(Long projectId, Long userId) {
        ProjectContext ctx = access.require(projectId, "APPLICATION_GROUP_SUPPORT_VIEW");
        var visible = customerAccess.visibility(ctx);
        List<SupportMember> rows = members.findBySupportUserIdAndProjectIdAndStatusOrderById(userId, projectId,
                RecordStatus.ACTIVE);
        Map<Long, ApplicationGroup> groupById = groups
                .findByProjectIdAndIdIn(projectId, rows.stream().map(SupportMember::getApplicationGroupId).toList())
                .stream().collect(Collectors.toMap(ApplicationGroup::getId, g -> g));
        Set<Long> visibleGroups = visible.restricted()
                ? new HashSet<>(assignments.activeGroupIdsOfCustomers(projectId, visible.queryIds(),
                        RecordStatus.ACTIVE))
                : null;
        return rows.stream().filter(m -> visibleGroups == null || visibleGroups.contains(m.getApplicationGroupId()))
                .map(m -> {
                    ApplicationGroup g = groupById.get(m.getApplicationGroupId());
                    return new SupportAssignmentResponse(m.getId(), g.getId(), g.getGroupName(), g.getGroupCode(),
                            g.getStatus(), m.getSupportRole());
                }).toList();
    }

    /** Callers must already have verified access to the group. */
    @Transactional(readOnly = true)
    public List<SupportMemberResponse> membersOf(ApplicationGroup g, boolean includeInactive) {
        return responses(includeInactive
                ? members.findByApplicationGroupIdAndProjectIdOrderById(g.getId(), g.getProjectId())
                : members.findByApplicationGroupIdAndProjectIdAndStatusOrderById(g.getId(), g.getProjectId(),
                        RecordStatus.ACTIVE));
    }

    private Optional<SupportMember> activeLead(ApplicationGroup g) {
        return members.findFirstByApplicationGroupIdAndSupportRoleAndStatus(g.getId(), SupportRole.SUPPORT_LEAD,
                RecordStatus.ACTIVE);
    }

    private void requireEligible(Long projectId, User u) {
        if (!u.isActive()) {
            throw new ApiException(ErrorCode.INVALID_MEMBERSHIP, "User " + u.getUsername() + " is inactive");
        }
        if (!access.isEligibleMember(projectId, u.getId(), SUPPORT_ELIGIBILITY)) {
            throw new ApiException(ErrorCode.INVALID_MEMBERSHIP,
                    "User " + u.getUsername() + " must be an active developer in this project");
        }
    }

    private SupportMember member(ApplicationGroup g, Long memberId) {
        return members.findByIdAndApplicationGroupIdAndProjectId(memberId, g.getId(), g.getProjectId())
                .orElseThrow(() -> ApiException.notFound("Support member"));
    }

    private static SupportRole role(SupportMemberInput in) {
        return in.supportRole() == null ? SupportRole.SUPPORT_MEMBER : in.supportRole();
    }

    private void stamp(SupportMember m, ProjectContext ctx) {
        m.setUpdatedBy(ctx.userId());
        m.setUpdatedDate(time.now());
    }

    private List<SupportMemberResponse> responses(List<SupportMember> rows) {
        Map<Long, User> byId = users.findAllById(rows.stream().map(SupportMember::getSupportUserId).toList())
                .stream().collect(Collectors.toMap(User::getId, u -> u));
        return rows.stream().map(m -> {
            User u = byId.get(m.getSupportUserId());
            return new SupportMemberResponse(m.getId(), m.getApplicationGroupId(), m.getSupportUserId(),
                    u.getUsername(), u.getFullName(), u.getEmail(), u.isActive(), m.getSupportRole(), m.getStatus(),
                    m.getAddedBy(), m.getAddedDate(), m.getUpdatedDate());
        }).toList();
    }
}
