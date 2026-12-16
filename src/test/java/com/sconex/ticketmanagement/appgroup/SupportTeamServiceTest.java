package com.sconex.ticketmanagement.appgroup;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.sconex.ticketmanagement.appgroup.AppGroupDtos.*;
import com.sconex.ticketmanagement.audit.AuditService;
import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.customer.CustomerAccess;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.project.Project;
import com.sconex.ticketmanagement.security.AccessService;
import com.sconex.ticketmanagement.security.ProjectContext;
import com.sconex.ticketmanagement.user.User;
import com.sconex.ticketmanagement.user.UserRepository;

@ExtendWith(MockitoExtension.class)
class SupportTeamServiceTest {

    @Mock SupportMemberRepository members;
    @Mock ApplicationGroupRepository groups;
    @Mock CustomerApplicationGroupRepository assignments;
    @Mock UserRepository users;
    @Mock GroupAccess groupAccess;
    @Mock CustomerAccess customerAccess;
    @Mock AccessService access;
    @Mock AuditService audit;
    @Mock TimeProvider time;
    @InjectMocks SupportTeamService service;

    private ProjectContext ctx;
    private ApplicationGroup group;

    @BeforeEach
    void setUp() {
        Project project = new Project();
        project.setId(5L);
        ctx = new ProjectContext(project, 1L, Set.of("APPLICATION_GROUP_SUPPORT_ADD"));
        group = new ApplicationGroup();
        group.setId(10L);
        group.setProjectId(5L);
        group.setStatus(RecordStatus.ACTIVE);
        when(access.require(5L, "APPLICATION_GROUP_SUPPORT_ADD")).thenReturn(ctx);
        when(groupAccess.loadActive(ctx, 10L)).thenReturn(group);
    }

    private static User user(long id, boolean active) {
        User u = new User();
        u.setId(id);
        u.setUsername("u" + id);
        u.setActive(active);
        return u;
    }

    private static AddSupportMembersRequest request(SupportMemberInput... in) {
        return new AddSupportMembersRequest(List.of(in));
    }

    @Test
    void anIneligibleUserRejectsTheWholeBulkRequestBeforeAnythingIsSaved() {
        when(users.findAllById(any())).thenReturn(List.of(user(1, true), user(2, true)));
        when(access.isEligibleMember(5L, 1L, "TICKET_BE_ASSIGNED")).thenReturn(true);
        when(access.isEligibleMember(5L, 2L, "TICKET_BE_ASSIGNED")).thenReturn(false);

        ApiException e = assertThrows(ApiException.class, () -> service.add(5L, 10L,
                request(new SupportMemberInput(1L, null), new SupportMemberInput(2L, null))));

        assertEquals(ErrorCode.INVALID_MEMBERSHIP, e.code());
        verify(members, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test
    void inactiveUsersAreRejected() {
        when(users.findAllById(any())).thenReturn(List.of(user(1, false)));
        ApiException e = assertThrows(ApiException.class,
                () -> service.add(5L, 10L, request(new SupportMemberInput(1L, null))));
        assertEquals(ErrorCode.INVALID_MEMBERSHIP, e.code());
        verify(members, never()).saveAndFlush(any());
    }

    @Test
    void twoLeadsInOneRequestAreRejected() {
        ApiException e = assertThrows(ApiException.class, () -> service.add(5L, 10L,
                request(new SupportMemberInput(1L, SupportRole.SUPPORT_LEAD),
                        new SupportMemberInput(2L, SupportRole.SUPPORT_LEAD))));
        assertEquals(ErrorCode.VALIDATION_FAILED, e.code());
        verify(members, never()).saveAndFlush(any());
    }

    @Test
    void aLeadCannotBeAddedWhileTheGroupHasOne() {
        SupportMember lead = new SupportMember();
        lead.setId(99L);
        when(members.findFirstByApplicationGroupIdAndSupportRoleAndStatus(10L, SupportRole.SUPPORT_LEAD,
                RecordStatus.ACTIVE)).thenReturn(Optional.of(lead));
        ApiException e = assertThrows(ApiException.class, () -> service.add(5L, 10L,
                request(new SupportMemberInput(1L, SupportRole.SUPPORT_LEAD))));
        assertEquals(ErrorCode.DUPLICATE_RESOURCE, e.code());
        verify(members, never()).saveAndFlush(any());
    }

    @Test
    void anAlreadyActiveMemberIsADuplicate() {
        when(users.findAllById(any())).thenReturn(List.of(user(1, true)));
        when(access.isEligibleMember(5L, 1L, "TICKET_BE_ASSIGNED")).thenReturn(true);
        SupportMember existing = new SupportMember();
        existing.setStatus(RecordStatus.ACTIVE);
        when(members.findByApplicationGroupIdAndSupportUserId(10L, 1L)).thenReturn(Optional.of(existing));
        ApiException e = assertThrows(ApiException.class,
                () -> service.add(5L, 10L, request(new SupportMemberInput(1L, null))));
        assertEquals(ErrorCode.DUPLICATE_RESOURCE, e.code());
        verify(members, never()).saveAndFlush(any());
    }
}
