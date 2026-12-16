package com.sconex.ticketmanagement.security;

/** Authenticated identity. Permissions are intentionally resolved from the database on each check. */
public record UserPrincipal(Long id, String username, String sessionId) {
}
