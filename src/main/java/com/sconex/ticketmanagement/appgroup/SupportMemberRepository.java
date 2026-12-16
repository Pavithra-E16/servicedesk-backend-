package com.sconex.ticketmanagement.appgroup;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.sconex.ticketmanagement.common.RecordStatus;

public interface SupportMemberRepository extends JpaRepository<SupportMember, Long> {

    Optional<SupportMember> findByIdAndApplicationGroupIdAndProjectId(Long id, Long groupId, Long projectId);

    Optional<SupportMember> findByApplicationGroupIdAndSupportUserId(Long groupId, Long userId);

    List<SupportMember> findByApplicationGroupIdAndProjectIdOrderById(Long groupId, Long projectId);

    List<SupportMember> findByApplicationGroupIdAndProjectIdAndStatusOrderById(Long groupId, Long projectId,
            RecordStatus status);

    List<SupportMember> findByApplicationGroupIdInAndStatus(Collection<Long> groupIds, RecordStatus status);

    Optional<SupportMember> findFirstByApplicationGroupIdAndSupportRoleAndStatus(Long groupId, SupportRole role,
            RecordStatus status);

    List<SupportMember> findBySupportUserIdAndProjectIdAndStatusOrderById(Long userId, Long projectId,
            RecordStatus status);

    long countByApplicationGroupIdAndStatus(Long groupId, RecordStatus status);
}
