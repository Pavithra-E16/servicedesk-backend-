package com.sconex.ticketmanagement.customer;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.sconex.ticketmanagement.common.RecordStatus;

public interface BusinessCustomerRepository extends JpaRepository<BusinessCustomer, Long> {

    Optional<BusinessCustomer> findByIdAndProjectId(Long id, Long projectId);

    boolean existsByProjectIdAndCustomerCodeIgnoreCase(Long projectId, String code);

    boolean existsByProjectIdAndCustomerNameIgnoreCase(Long projectId, String name);

    boolean existsByProjectIdAndCustomerNameIgnoreCaseAndIdNot(Long projectId, String name, Long id);

    List<BusinessCustomer> findByProjectIdAndIdIn(Long projectId, Collection<Long> ids);

    /**
     * Customers are business users: only customers linked to a user who holds (or held) the BUSINESS_USER role
     * (roleId) in this project are listed. ids is only consulted when restricted is true.
     */
    @Query("""
            select c from BusinessCustomer c
            where c.projectId = :projectId
              and exists (select 1 from CustomerUser cu where cu.customerId = c.id and cu.projectId = :projectId
                    and exists (select 1 from ProjectUserRole r where r.projectId = :projectId
                          and r.userId = cu.userId and r.roleId = :roleId))
              and (:q is null or lower(c.customerName) like :q or lower(c.customerCode) like :q
                    or lower(c.contactEmail) like :q
                    or exists (select 1 from CustomerUser cu2, User u where cu2.customerId = c.id
                          and u.id = cu2.userId and lower(u.username) like :q))
              and (:status is null or c.status = :status)
              and (:restricted = false or c.id in :ids)
            """)
    Page<BusinessCustomer> search(@Param("projectId") Long projectId, @Param("roleId") Long roleId,
            @Param("q") String q, @Param("status") RecordStatus status, @Param("restricted") boolean restricted,
            @Param("ids") Collection<Long> ids, Pageable pageable);
}
