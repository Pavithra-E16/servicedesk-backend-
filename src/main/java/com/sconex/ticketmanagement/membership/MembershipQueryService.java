package com.sconex.ticketmanagement.membership;

import java.util.*;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sconex.ticketmanagement.auth.AuthDtos.ProjectAccess;
import com.sconex.ticketmanagement.project.Project;
import com.sconex.ticketmanagement.project.ProjectRepository;
import com.sconex.ticketmanagement.role.Permission;
import com.sconex.ticketmanagement.role.Role;
import com.sconex.ticketmanagement.role.RoleRepository;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MembershipQueryService {

    private final ProjectUserRoleRepository assignments;
    private final ProjectRepository projects;
    private final RoleRepository roles;

    public List<ProjectAccess> projectsOf(Long userId) {
        Map<Long, List<ProjectUserRole>> byProject = assignments
                .findByUserIdAndStatus(userId, AssignmentStatus.ACTIVE).stream()
                .filter(a -> a.getProjectId() != null)
                .collect(Collectors.groupingBy(ProjectUserRole::getProjectId, TreeMap::new, Collectors.toList()));
        Map<Long, Role> roleById = roles.findAllByOrderById().stream()
                .collect(Collectors.toMap(Role::getId, r -> r));
        Map<Long, Project> projectById = projects.findAllById(byProject.keySet()).stream()
                .collect(Collectors.toMap(Project::getId, p -> p));
        return byProject.entrySet().stream().map(e -> {
            Project p = projectById.get(e.getKey());
            List<Role> held = e.getValue().stream().map(a -> roleById.get(a.getRoleId())).toList();
            return new ProjectAccess(p.getId(), p.getCode(), p.getName(),
                    held.stream().map(Role::getCode).sorted().toList(),
                    held.stream().flatMap(r -> r.getPermissions().stream()).map(Permission::getCode)
                            .collect(Collectors.toCollection(TreeSet::new)));
        }).toList();
    }
}
