package com.sconex.ticketmanagement.customer;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.sconex.ticketmanagement.common.RecordStatus;

public interface CustomerUserRepository extends JpaRepository<CustomerUser, Long> {

    Optional<CustomerUser> findByIdAndProjectId(Long id, Long projectId);

    Optional<CustomerUser> findByIdAndCustomerIdAndProjectId(Long id, Long customerId, Long projectId);

    Optional<CustomerUser> findByCustomerIdAndUserId(Long customerId, Long userId);

    List<CustomerUser> findByCustomerIdAndProjectIdOrderById(Long customerId, Long projectId);

    List<CustomerUser> findByCustomerIdAndProjectIdAndStatusOrderById(Long customerId, Long projectId,
            RecordStatus status);

    List<CustomerUser> findByCustomerIdAndPrimaryTrueAndStatus(Long customerId, RecordStatus status);

    long countByCustomerIdAndStatus(Long customerId, RecordStatus status);

    /** Customers the user is actively associated with in the project. */
    @Query("""
            select cu.customerId from CustomerUser cu
            where cu.projectId = :projectId and cu.userId = :userId and cu.status = :status
            """)
    List<Long> customerIdsOf(@Param("projectId") Long projectId, @Param("userId") Long userId,
            @Param("status") RecordStatus status);

    /** The caller's own active associations in the project (one per customer). */
    List<CustomerUser> findByProjectIdAndUserIdAndStatus(Long projectId, Long userId, RecordStatus status);

    List<CustomerUser> findByIdIn(Collection<Long> ids);

    List<CustomerUser> findByProjectIdAndUserId(Long projectId, Long userId);

    List<CustomerUser> findByUserId(Long userId);

    List<CustomerUser> findByCustomerIdIn(Collection<Long> customerIds);

    long countByCustomerId(Long customerId);
}
