package com.sconex.ticketmanagement.appgroup;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.sconex.ticketmanagement.common.RecordStatus;

public interface CustomerApplicationGroupRepository extends JpaRepository<CustomerApplicationGroup, Long> {

    Optional<CustomerApplicationGroup> findByApplicationGroupIdAndCustomerId(Long groupId, Long customerId);

    List<CustomerApplicationGroup> findByApplicationGroupIdAndProjectIdOrderById(Long groupId, Long projectId);

    List<CustomerApplicationGroup> findByApplicationGroupIdAndProjectIdAndStatusOrderById(Long groupId,
            Long projectId, RecordStatus status);

    /** Every assignment of the given customer to any of the given groups, whatever its status. */
    List<CustomerApplicationGroup> findByCustomerIdAndApplicationGroupIdIn(Long customerId,
            Collection<Long> groupIds);

    /** Groups with an ACTIVE assignment to at least one of the customers. */
    @Query("""
            select distinct l.applicationGroupId from CustomerApplicationGroup l
            where l.projectId = :projectId and l.customerId in :customerIds and l.status = :active
            """)
    List<Long> activeGroupIdsOfCustomers(@Param("projectId") Long projectId,
            @Param("customerIds") Collection<Long> customerIds, @Param("active") RecordStatus active);

    /** Number of ACTIVE assignments of the group to one of the customers (pass a non-empty list). */
    @Query("""
            select count(l) from CustomerApplicationGroup l
            where l.applicationGroupId = :groupId and l.status = :active and l.customerId in :customerIds
            """)
    long countActiveAssignments(@Param("groupId") Long groupId, @Param("customerIds") Collection<Long> customerIds,
            @Param("active") RecordStatus active);

    /**
     * Customers a group is actively assigned to, counting only ACTIVE customers. restricted limits the count to
     * the customerIds (the ones the caller may see); ids is only consulted then.
     */
    @Query("""
            select count(l) from CustomerApplicationGroup l, BusinessCustomer c
            where c.id = l.customerId and l.applicationGroupId = :groupId
              and l.status = :active and c.status = :active
              and (:restricted = false or l.customerId in :ids)
            """)
    long countActiveCustomers(@Param("groupId") Long groupId, @Param("restricted") boolean restricted,
            @Param("ids") Collection<Long> ids, @Param("active") RecordStatus active);

    /** Active groups per customer, as (customerId, count) rows. */
    @Query("""
            select l.customerId, count(l) from CustomerApplicationGroup l, ApplicationGroup g
            where g.id = l.applicationGroupId and l.projectId = :projectId and l.customerId in :customerIds
              and l.status = :active and g.status = :active
            group by l.customerId
            """)
    List<Object[]> activeGroupCounts(@Param("projectId") Long projectId,
            @Param("customerIds") Collection<Long> customerIds, @Param("active") RecordStatus active);

    /** Distinct active applications of a customer's active groups, as (customerId, count) rows. */
    @Query("""
            select l.customerId, count(distinct a.id)
            from CustomerApplicationGroup l, ApplicationGroup g, GroupApplication ga, Application a
            where g.id = l.applicationGroupId and ga.applicationGroupId = g.id and a.id = ga.applicationId
              and l.projectId = :projectId and l.customerId in :customerIds
              and l.status = :active and g.status = :active and ga.status = :active and a.status = :active
            group by l.customerId
            """)
    List<Object[]> activeApplicationCounts(@Param("projectId") Long projectId,
            @Param("customerIds") Collection<Long> customerIds, @Param("active") RecordStatus active);

    /**
     * The (group, customer) pairs for the ticket form: ACTIVE assignment, ACTIVE group, ACTIVE customer.
     * allGroups = true returns every pair of the project, otherwise only the pairs of the customerIds or of the
     * groupIds (pass non-empty lists).
     */
    @Query("""
            select g, c from CustomerApplicationGroup l, ApplicationGroup g, BusinessCustomer c
            where g.id = l.applicationGroupId and c.id = l.customerId
              and l.projectId = :projectId and l.status = :active and g.status = :active and c.status = :active
              and (:allGroups = true or l.customerId in :customerIds or l.applicationGroupId in :groupIds)
            order by g.groupName, c.customerName, g.id, c.id
            """)
    List<Object[]> findActivePairsForTicketForm(@Param("projectId") Long projectId,
            @Param("active") RecordStatus active, @Param("allGroups") boolean allGroups,
            @Param("customerIds") Collection<Long> customerIds, @Param("groupIds") Collection<Long> groupIds);
}
