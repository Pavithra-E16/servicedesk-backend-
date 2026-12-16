package com.sconex.ticketmanagement.role;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RoleRepository extends JpaRepository<Role, Long> {

    boolean existsByCodeIgnoreCase(String code);

    @EntityGraph(attributePaths = "permissions")
    Optional<Role> findByCode(String code);

    @EntityGraph(attributePaths = "permissions")
    List<Role> findByCodeIn(java.util.Collection<String> codes);

    @EntityGraph(attributePaths = "permissions")
    List<Role> findAllByOrderById();
}
