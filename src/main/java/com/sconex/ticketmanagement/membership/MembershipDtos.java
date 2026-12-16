package com.sconex.ticketmanagement.membership;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

public final class MembershipDtos {

    private MembershipDtos() {
    }

    public record AddMemberRequest(@NotNull Long userId, @NotEmpty Set<@NotBlank String> roles) {
    }

    public record RolesRequest(@NotEmpty Set<@NotBlank String> roles) {
    }

    public record GlobalRolesRequest(@NotNull Set<@NotBlank String> roles) {
    }

    public record MemberResponse(Long userId, String username, String fullName, String email, boolean active,
            List<MemberRole> roles) {
    }

    public record MemberRole(String role, Long assignedBy, Instant assignedDate) {
    }
}
