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

public interface ApplicationRepository extends JpaRepository<Application, Long> {

    Optional<Application> findByIdAndProjectId(Long id, Long projectId);

    List<Application> findByProjectIdAndIdIn(Long projectId, Collection<Long> ids);

    boolean existsByProjectIdAndApplicationCodeIgnoreCase(Long projectId, String code);

    /**
     * restricted limits results to applications used by an active group actively assigned to one of the customerIds;
     * groupId, when set, limits results to applications actively linked to that group.
     */
    @Query("""
            select a from Application a
            where a.projectId = :projectId
              and (:q is null or lower(a.applicationName) like :q or lower(a.applicationCode) like :q)
              and (:status is null or a.status = :status)
              and (:groupId is null or a.id in (select ga.applicationId from GroupApplication ga
                     where ga.applicationGroupId = :groupId and ga.status = :active))
              and (:restricted = false or a.id in (select ga2.applicationId from GroupApplication ga2
                     where ga2.status = :active
                       and ga2.applicationGroupId in (select l.applicationGroupId from CustomerApplicationGroup l
                         where l.customerId in :customerIds and l.status = :active)
                       and ga2.applicationGroupId in (select g.id from ApplicationGroup g
                         where g.status = :active)))
            """)
    Page<Application> search(@Param("projectId") Long projectId, @Param("q") String q,
            @Param("status") RecordStatus status, @Param("groupId") Long groupId,
            @Param("restricted") boolean restricted, @Param("customerIds") Collection<Long> customerIds,
            @Param("active") RecordStatus active, Pageable pageable);
}
