package com.sconex.ticketmanagement.auth;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    boolean existsByFamilyIdAndRevokedDateIsNull(String familyId);

    /** Returns 1 for exactly one of several concurrent callers. */
    @Modifying(flushAutomatically = true)
    @Query("update RefreshToken t set t.revokedDate = :now where t.id = :id and t.revokedDate is null")
    int revoke(@Param("id") Long id, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("update RefreshToken t set t.revokedDate = :now where t.familyId = :family and t.revokedDate is null")
    int revokeFamily(@Param("family") String familyId, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("update RefreshToken t set t.revokedDate = :now where t.userId = :userId and t.revokedDate is null")
    int revokeAllForUser(@Param("userId") Long userId, @Param("now") Instant now);
}
