package com.sconex.ticketmanagement.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.audit.AuditService;
import com.sconex.ticketmanagement.auth.AuthDtos.*;
import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.config.AppProperties;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.membership.MembershipQueryService;
import com.sconex.ticketmanagement.membership.ProjectUserRoleRepository;
import com.sconex.ticketmanagement.security.CurrentUser;
import com.sconex.ticketmanagement.security.JwtService;
import com.sconex.ticketmanagement.user.User;
import com.sconex.ticketmanagement.user.UserRepository;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
// Failed logins and token-reuse revocations must be committed even though the request fails.
@Transactional(noRollbackFor = ApiException.class)
public class AuthService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final ProjectUserRoleRepository assignments;
    private final MembershipQueryService memberships;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwt;
    private final AppProperties properties;
    private final CurrentUser currentUser;
    private final AuditService audit;
    private final TimeProvider time;

    public TokenResponse login(LoginRequest request) {
        User user = users.findByUsernameIgnoreCase(request.username()).orElse(null);
        Instant now = time.now();
        // Same message for every failure so accounts cannot be enumerated.
        ApiException rejected = new ApiException(ErrorCode.INVALID_CREDENTIALS, "Invalid username or password");
        if (user == null) {
            audit.log("LOGIN_FAILED", "USER", null, null, null, "unknown username");
            throw rejected;
        }
        if (!user.isActive() || (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now))) {
            audit.log("LOGIN_BLOCKED", "USER", user.getId(), null, user.getId(), "inactive or locked");
            throw rejected;
        }
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            user.setFailedLogins(user.getFailedLogins() + 1);
            if (user.getFailedLogins() >= properties.security().maxFailedLogins()) {
                user.setLockedUntil(now.plus(properties.security().lockDuration()));
                user.setFailedLogins(0);
            }
            audit.log("LOGIN_FAILED", "USER", user.getId(), null, user.getId(), "bad password");
            throw rejected;
        }
        user.setFailedLogins(0);
        user.setLockedUntil(null);
        audit.log("LOGIN", "USER", user.getId(), null, user.getId(), null);
        return issue(user, UUID.randomUUID().toString());
    }

    public TokenResponse refresh(String rawToken) {
        ApiException invalid = new ApiException(ErrorCode.INVALID_TOKEN, "Invalid or expired refresh token");
        RefreshToken token = refreshTokens.findByTokenHash(hash(rawToken)).orElseThrow(() -> invalid);
        Instant now = time.now();
        if (token.getRevokedDate() != null || refreshTokens.revoke(token.getId(), now) != 1) {
            // A rotated token was replayed: assume theft and end the whole session.
            refreshTokens.revokeFamily(token.getFamilyId(), now);
            audit.log("REFRESH_TOKEN_REUSE", "USER", token.getUserId(), null, token.getUserId(), null);
            throw invalid;
        }
        if (!token.getExpiresDate().isAfter(now)) {
            throw invalid;
        }
        User user = users.findById(token.getUserId()).filter(User::isActive).orElseThrow(() -> invalid);
        return issue(user, token.getFamilyId());
    }

    public void logout(String rawToken) {
        refreshTokens.findByTokenHash(hash(rawToken))
                .filter(t -> t.getUserId().equals(currentUser.id()))
                .ifPresent(t -> refreshTokens.revokeFamily(t.getFamilyId(), time.now()));
        // The session that made this call is ended too.
        refreshTokens.revokeFamily(currentUser.principal().sessionId(), time.now());
        audit.log("LOGOUT", "USER", currentUser.id(), null, currentUser.id(), null);
    }

    public void changePassword(ChangePasswordRequest request) {
        User user = users.findById(currentUser.id()).orElseThrow(() -> ApiException.notFound("User"));
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Current password is incorrect");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        refreshTokens.revokeAllForUser(user.getId(), time.now());
        audit.log("PASSWORD_CHANGED", "USER", user.getId(), null, user.getId(), null);
    }

    @Transactional(readOnly = true)
    public MeResponse me() {
        User user = users.findById(currentUser.id()).orElseThrow(() -> ApiException.notFound("User"));
        return new MeResponse(user.getId(), user.getUsername(), user.getEmail(), user.getFullName(),
                assignments.globalPermissions(user.getId()), memberships.projectsOf(user.getId()));
    }

    private TokenResponse issue(User user, String familyId) {
        byte[] bytes = new byte[48];
        RANDOM.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now = time.now();
        RefreshToken token = new RefreshToken();
        token.setUserId(user.getId());
        token.setTokenHash(hash(raw));
        token.setFamilyId(familyId);
        token.setIssuedDate(now);
        token.setExpiresDate(now.plus(properties.security().refreshTokenTtl()));
        refreshTokens.save(token);
        return new TokenResponse(jwt.createAccessToken(user.getId(), user.getUsername(), familyId), raw, "Bearer",
                properties.security().accessTokenTtl().toSeconds());
    }

    /** Only the SHA-256 hash of a refresh token is stored. */
    private static String hash(String raw) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
