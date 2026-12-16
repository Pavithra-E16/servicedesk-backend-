package com.sconex.ticketmanagement.appgroup;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.sconex.ticketmanagement.common.RecordStatus;

public interface ApplicationGroupRepository extends JpaRepository<ApplicationGroup, Long> {

    Optional<ApplicationGroup> findByIdAndProjectId(Long id, Long projectId);

    boolean existsByProjectIdAndGroupCodeIgnoreCase(Long projectId, String code);

    boolean existsByProjectIdAndGroupCodeIgnoreCaseAndIdNot(Long projectId, String code, Long id);

    boolean existsByProjectIdAndGroupNameIgnoreCase(Long projectId, String name);

    boolean existsByProjectIdAndGroupNameIgnoreCaseAndIdNot(Long projectId, String name, Long id);

    List<ApplicationGroup> findByProjectIdAndIdIn(Long projectId, Collection<Long> ids);

    /** Groups with an ACTIVE assignment to the customer, whatever the group's own status. */
    @Query("""
            select g from ApplicationGroup g
            where g.projectId = :projectId
              and g.id in (select l.applicationGroupId from CustomerApplicationGroup l
                           where l.customerId = :customerId and l.status = :active)
            order by g.groupName, g.id
            """)
    List<ApplicationGroup> findAssignedToCustomer(@Param("projectId") Long projectId,
            @Param("customerId") Long customerId, @Param("active") RecordStatus active);

    /**
     * Project groups. customerId, when set, keeps the groups actively assigned to that customer. restricted limits
     * the result to groups actively assigned to one of ids (the customers the caller may see).
     */
    @Query("""
            select g from ApplicationGroup g
            where g.projectId = :projectId
              and (:q is null or lower(g.groupName) like :q or lower(g.groupCode) like :q)
              and (:status is null or g.status = :status)
              and (:customerId is null or g.id in (select l.applicationGroupId from CustomerApplicationGroup l
                     where l.customerId = :customerId and l.status = :active))
              and (:restricted = false or g.id in (select l2.applicationGroupId from CustomerApplicationGroup l2
                     where l2.customerId in :ids and l2.status = :active))
            """)
    Page<ApplicationGroup> search(@Param("projectId") Long projectId, @Param("q") String q,
            @Param("status") RecordStatus status, @Param("customerId") Long customerId,
            @Param("restricted") boolean restricted, @Param("ids") Collection<Long> ids,
            @Param("active") RecordStatus active, Pageable pageable);
}
