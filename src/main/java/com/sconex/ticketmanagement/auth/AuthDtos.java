package com.sconex.ticketmanagement.auth;

import java.util.List;
import java.util.Set;

import com.sconex.ticketmanagement.user.UserDtos;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record LoginRequest(@NotBlank @Size(max = 200) @Schema(example = "jdoe@example.com") String username,
            @NotBlank @Size(max = 72) String password) {
    }

    public record RefreshRequest(@NotBlank @Size(max = 200) String refreshToken) {
    }

    public record ChangePasswordRequest(@NotBlank String currentPassword,
            @NotBlank @Pattern(regexp = UserDtos.PASSWORD_REGEX, message = UserDtos.PASSWORD_MESSAGE)
            String newPassword) {
    }

    public record TokenResponse(String accessToken, String refreshToken, String tokenType, long expiresInSeconds) {
    }

    public record MeResponse(Long id, String username, String email, String fullName,
            Set<String> globalPermissions, List<ProjectAccess> projects) {
    }

    public record ProjectAccess(Long projectId, String projectCode, String projectName, List<String> roles,
            Set<String> permissions) {
    }
}
