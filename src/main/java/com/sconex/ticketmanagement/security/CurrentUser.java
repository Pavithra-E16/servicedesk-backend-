package com.sconex.ticketmanagement.security;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import com.sconex.ticketmanagement.exception.ApiException;
import com.sconex.ticketmanagement.exception.ErrorCode;

@Component
public class CurrentUser {

    public UserPrincipal principal() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserPrincipal p) {
            return p;
        }
        throw new ApiException(ErrorCode.UNAUTHENTICATED, "Authentication required");
    }

    public Long id() {
        return principal().id();
    }
}
