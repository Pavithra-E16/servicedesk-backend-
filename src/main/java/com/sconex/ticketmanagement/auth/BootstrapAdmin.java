package com.sconex.ticketmanagement.auth;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.audit.AuditService;
import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.config.AppProperties;
import com.sconex.ticketmanagement.membership.AssignmentStatus;
import com.sconex.ticketmanagement.membership.ProjectUserRole;
import com.sconex.ticketmanagement.membership.ProjectUserRoleRepository;
import com.sconex.ticketmanagement.role.Role;
import com.sconex.ticketmanagement.role.RoleRepository;
import com.sconex.ticketmanagement.user.User;
import com.sconex.ticketmanagement.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** Creates the first super administrator on an empty database. No default password exists. */
@Slf4j
@Component
@RequiredArgsConstructor
public class BootstrapAdmin implements ApplicationRunner {

    private final AppProperties properties;
    private final UserRepository users;
    private final RoleRepository roles;
    private final ProjectUserRoleRepository assignments;
    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;
    private final TimeProvider time;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (users.count() > 0) {
            return;
        }
        var cfg = properties.bootstrap();
        if (cfg.adminPassword() == null || cfg.adminPassword().length() < 8) {
            log.warn("No users exist. Set BOOTSTRAP_ADMIN_PASSWORD (min 8 characters) to create the first admin.");
            return;
        }
        User user = new User();
        user.setUsername(cfg.adminUsername());
        user.setEmail(cfg.adminEmail());
        user.setFullName("Super Administrator");
        user.setPasswordHash(passwordEncoder.encode(cfg.adminPassword()));
        user.setActive(true);
        user.setCreatedDate(time.now());
        users.save(user);

        Role role = roles.findByCode("SUPER_ADMIN").orElseThrow();
        ProjectUserRole assignment = new ProjectUserRole();
        assignment.setUserId(user.getId());
        assignment.setRoleId(role.getId());
        assignment.setAssignedDate(time.now());
        assignment.setStatus(AssignmentStatus.ACTIVE);
        assignments.save(assignment);
        audit.log("BOOTSTRAP_ADMIN_CREATED", "USER", user.getId(), null, user.getId(), user.getUsername());
        log.info("Created initial administrator '{}'", user.getUsername());
    }
}
