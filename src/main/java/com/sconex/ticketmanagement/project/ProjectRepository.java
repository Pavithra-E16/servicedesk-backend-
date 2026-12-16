package com.sconex.ticketmanagement.project;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProjectRepository extends JpaRepository<Project, Long> {

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);

    /** all = true returns every project; otherwise only those the user is an active member of. */
    @Query("""
            select p from Project p
            where (:q is null or lower(p.name) like :q or lower(p.code) like :q)
              and (:status is null or p.status = :status)
              and (:all = true or exists (select 1 from ProjectUserRole r where r.projectId = p.id
                     and r.userId = :userId
                     and r.status = com.sconex.ticketmanagement.membership.AssignmentStatus.ACTIVE))
            """)
    Page<Project> search(@Param("q") String q, @Param("status") ProjectStatus status, @Param("all") boolean all,
            @Param("userId") Long userId, Pageable pageable);
}
