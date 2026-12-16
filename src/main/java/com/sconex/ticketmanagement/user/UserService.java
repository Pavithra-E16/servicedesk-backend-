package com.sconex.ticketmanagement.user;

import java.util.Locale;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.audit.AuditService;
import com.sconex.ticketmanagement.auth.RefreshTokenRepository;
import com.sconex.ticketmanagement.common.DeletionGuard;
import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.common.Pages;
import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.security.CurrentUser;
import com.sconex.ticketmanagement.user.UserDtos.CreateUserRequest;
import com.sconex.ticketmanagement.user.UserDtos.UpdateUserRequest;
import com.sconex.ticketmanagement.user.UserDtos.UserResponse;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
@PreAuthorize("@access.global('USER_MANAGE')")
public class UserService {

    private final UserRepository users;
    private final com.sconex.ticketmanagement.membership.ProjectUserRoleRepository assignments;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;
    private final CurrentUser currentUser;
    private final TimeProvider time;
    private final com.sconex.ticketmanagement.common.DeletionGuard guard;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final com.sconex.ticketmanagement.customer.CustomerProvisioningService customerProvisioning;

    public UserResponse create(CreateUserRequest r) {
        String email = r.email().toLowerCase(Locale.ROOT);
        if (users.existsByUsernameIgnoreCase(email) || users.existsByEmailIgnoreCase(email)) {
            throw new ApiException(ErrorCode.DUPLICATE_RESOURCE, "Email already exists");
        }
        User u = new User();
        u.setUsername(email);
        u.setEmail(email);
        u.setFullName(r.fullName().trim());
        u.setPasswordHash(passwordEncoder.encode(r.password()));
        u.setActive(true);
        u.setCreatedBy(currentUser.id());
        u.setCreatedDate(time.now());
        users.save(u);
        audit.log("USER_CREATED", "USER", u.getId(), null, currentUser.id(), u.getUsername());
        return UserResponse.of(u);
    }

    public UserResponse update(Long id, UpdateUserRequest r) {
        User u = find(id);
        if (r.newPassword() != null) {
            requireMayResetPassword(id);
        }
        if (users.existsByEmailIgnoreCaseAndIdNot(r.email(), id)) {
            throw new ApiException(ErrorCode.DUPLICATE_RESOURCE, "Email already exists");
        }
        String email = r.email().toLowerCase(Locale.ROOT);
        // Accounts that sign in with their email keep doing so after it changes; older usernames stay as they are.
        if (u.getUsername().equalsIgnoreCase(u.getEmail())) {
            u.setUsername(email);
        }
        u.setEmail(email);
        u.setFullName(r.fullName().trim());
        if (r.newPassword() != null) {
            u.setPasswordHash(passwordEncoder.encode(r.newPassword()));
            u.setFailedLogins(0);
            u.setLockedUntil(null);
            refreshTokens.revokeAllForUser(id, time.now());
        }
        touch(u);
        customerProvisioning.syncUser(id);
        audit.log("USER_UPDATED", "USER", id, null, currentUser.id(),
                r.newPassword() != null ? "profile and password" : "profile");
        return UserResponse.of(u);
    }

    public UserResponse setActive(Long id, boolean active) {
        if (!active && id.equals(currentUser.id())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "You cannot deactivate your own account");
        }
        User u = find(id);
        u.setActive(active);
        touch(u);
        if (!active) {
            refreshTokens.revokeAllForUser(id, time.now());
        }
        customerProvisioning.syncUser(id);
        audit.log(active ? "USER_ACTIVATED" : "USER_DEACTIVATED", "USER", id, null, currentUser.id(), null);
        return UserResponse.of(u);
    }

    /**
     * Permanently deletes a user that has no history. Anyone who created or worked on tickets, logged work,
     * holds a project role or appears in the audit trail is kept (deactivate instead) so history stays intact.
     */
    public void delete(Long id) {
        DeletionGuard.requireValidId(id);
        if (id.equals(currentUser.id())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "You cannot delete your own account");
        }
        User u = find(id);
        guard.requireNoDependents("User", id, java.util.List.of(
                DeletionGuard.ref("tickets", "select count(*) from tickets where created_by = ? or assigned_to = ?"
                        + " or resolved_by = ? or reopened_by = ?"),
                DeletionGuard.ref("ticket assignment history", "select count(*) from ticket_assignment_history"
                        + " where new_assignee = ? or assigned_by = ? or previous_assignee = ?"),
                DeletionGuard.ref("ticket history", "select count(*) from ticket_history where changed_by = ?"),
                DeletionGuard.ref("worklogs", "select count(*) from worklogs where developer_id = ?"),
                DeletionGuard.ref("worklog history", "select count(*) from worklog_history where changed_by = ?"),
                DeletionGuard.ref("attachments", "select count(*) from attachments where uploaded_by = ?"),
                DeletionGuard.ref("project/role assignments",
                        "select count(*) from project_user_roles where user_id = ?"),
                DeletionGuard.ref("audit log entries", "select count(*) from audit_logs where actor_id = ?")));
        // Only transient per-user data goes with the user.
        jdbc.update("delete from refresh_tokens where user_id = ?", id);
        jdbc.update("delete from notifications where user_id = ?", id);
        users.delete(u);
        users.flush();
        audit.log("USER_DELETED", "USER", id, null, currentUser.id(), u.getUsername());
    }

    @Transactional(readOnly = true)
    public UserResponse get(Long id) {
        return UserResponse.of(find(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> search(String q, Boolean active, Pageable pageable) {
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
        return PageResponse.of(users
                .search(like, active, Pages.safe(pageable, Sort.by("id"), "id", "username", "fullName", "email",
                        "createdDate"))
                .map(UserResponse::of));
    }

    /** Setting a password is as good as signing in as that user, so it must not give the caller more rights. */
    private void requireMayResetPassword(Long targetId) {
        if (!targetId.equals(currentUser.id()) && !assignments.globalPermissions(currentUser.id())
                .containsAll(assignments.globalPermissions(targetId))) {
            throw new ApiException(ErrorCode.ACCESS_DENIED,
                    "You cannot reset the password of a user who holds global permissions you do not have");
        }
    }

    private void touch(User u) {
        u.setUpdatedBy(currentUser.id());
        u.setUpdatedDate(time.now());
    }

    private User find(Long id) {
        return users.findById(id).orElseThrow(() -> ApiException.notFound("User"));
    }
}
