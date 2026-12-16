package com.sconex.ticketmanagement.user;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByUsernameIgnoreCase(String username);

    boolean existsByUsernameIgnoreCase(String username);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCaseAndIdNot(String email, Long id);

    @Query("""
            select u from User u
            where (:q is null or lower(u.username) like :q or lower(u.fullName) like :q or lower(u.email) like :q)
              and (:active is null or u.active = :active)
            """)
    Page<User> search(@Param("q") String q, @Param("active") Boolean active, Pageable pageable);

    /** Active users among the given ids, optionally filtered by a lower-cased LIKE pattern. */
    @Query("""
            select u from User u
            where u.id in :ids and u.active = true
              and (:q is null or lower(u.username) like :q or lower(u.fullName) like :q or lower(u.email) like :q)
            """)
    Page<User> searchAmong(@Param("ids") java.util.Collection<Long> ids, @Param("q") String q, Pageable pageable);
}
