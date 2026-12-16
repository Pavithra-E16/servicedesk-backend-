package com.sconex.ticketmanagement.appgroup;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.sconex.ticketmanagement.common.RecordStatus;

public interface GroupApplicationRepository extends JpaRepository<GroupApplication, Long> {

    Optional<GroupApplication> findByApplicationGroupIdAndApplicationId(Long groupId, Long applicationId);

    Optional<GroupApplication> findByIdAndApplicationGroupIdAndProjectId(Long id, Long groupId, Long projectId);

    List<GroupApplication> findByApplicationGroupIdAndProjectIdOrderById(Long groupId, Long projectId);

    List<GroupApplication> findByApplicationGroupIdAndProjectIdAndStatusOrderById(Long groupId, Long projectId,
            RecordStatus status);

    List<GroupApplication> findByApplicationGroupIdInAndStatus(Collection<Long> groupIds, RecordStatus status);

    List<GroupApplication> findByApplicationIdAndProjectIdOrderById(Long applicationId, Long projectId);

    long countByApplicationGroupIdAndStatus(Long groupId, RecordStatus status);
}
