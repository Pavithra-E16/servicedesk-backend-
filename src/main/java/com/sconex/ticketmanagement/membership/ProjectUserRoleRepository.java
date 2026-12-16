package com.sconex.ticketmanagement.membership;

import java.util.List;
import java.util.Set;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProjectUserRoleRepository extends JpaRepository<ProjectUserRole, Long> {

    List<ProjectUserRole> findByProjectIdAndUserId(Long projectId, Long userId);

    List<ProjectUserRole> findByProjectIdAndStatus(Long projectId, AssignmentStatus status);

    List<ProjectUserRole> findByUserIdAndStatus(Long userId, AssignmentStatus status);

    List<ProjectUserRole> findByUserIdAndProjectIdIsNull(Long userId);

    boolean existsByRoleIdAndStatus(Long roleId, AssignmentStatus status);

    long countByProjectIdAndRoleIdAndStatus(Long projectId, Long roleId, AssignmentStatus status);

    @Query(value = """
            select p.code from project_user_roles pur
              join role_permissions rp on rp.role_id = pur.role_id
              join permissions p on p.id = rp.permission_id
             where pur.user_id = :userId and pur.status = 'ACTIVE' and pur.project_id is null
            """, nativeQuery = true)
    Set<String> globalPermissions(@Param("userId") Long userId);

    @Query(value = """
            select p.code from project_user_roles pur
              join role_permissions rp on rp.role_id = pur.role_id
              join permissions p on p.id = rp.permission_id
             where pur.user_id = :userId and pur.status = 'ACTIVE' and pur.project_id = :projectId
            """, nativeQuery = true)
    Set<String> projectPermissions(@Param("userId") Long userId, @Param("projectId") Long projectId);

    /** Active users who hold the permission through a role in this project. */
    @Query(value = """
            select distinct u.id from project_user_roles pur
              join users u on u.id = pur.user_id
              join role_permissions rp on rp.role_id = pur.role_id
              join permissions p on p.id = rp.permission_id
             where pur.project_id = :projectId and pur.status = 'ACTIVE' and u.active = 1 and p.code = :permission
            """, nativeQuery = true)
    List<Long> usersWithPermission(@Param("projectId") Long projectId, @Param("permission") String permission);
}
