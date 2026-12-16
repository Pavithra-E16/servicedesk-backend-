package com.sconex.ticketmanagement.security;

import java.util.Set;

import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;
import com.sconex.ticketmanagement.project.Project;

public record ProjectContext(Project project, Long userId, Set<String> permissions) {

    public boolean has(String permission) {
        return permissions.contains(permission);
    }

    public void require(String permission) {
        if (!has(permission)) {
            throw new ApiException(ErrorCode.ACCESS_DENIED, "Missing permission " + permission);
        }
    }

    public Long projectId() {
        return project.getId();
    }
}
