package com.sconex.ticketmanagement.user;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class UserDtos {

    private UserDtos() {
    }

    /** 8-72 characters (BCrypt limit) with at least one letter and one digit. */
    public static final String PASSWORD_REGEX = "^(?=.*[A-Za-z])(?=.*\\d).{8,72}$";
    public static final String PASSWORD_MESSAGE = "must be 8-72 characters with at least one letter and one digit";

    /** The email address is also the username. */
    public record CreateUserRequest(
            @NotBlank @Email @Size(max = 200) @Schema(example = "jdoe@example.com") String email,
            @NotBlank @Size(max = 150) @Schema(example = "Jane Doe") String fullName,
            @NotBlank @Pattern(regexp = PASSWORD_REGEX, message = PASSWORD_MESSAGE) String password) {
    }

    public record UpdateUserRequest(
            @NotBlank @Email @Size(max = 200) String email,
            @NotBlank @Size(max = 150) String fullName,
            @Pattern(regexp = PASSWORD_REGEX, message = PASSWORD_MESSAGE) String newPassword) {
    }

    public record StatusRequest(@NotNull Boolean active) {
    }

    public record UserResponse(Long id, String username, String email, String fullName, boolean active,
            Instant createdDate, Instant updatedDate) {

        public static UserResponse of(User u) {
            return new UserResponse(u.getId(), u.getUsername(), u.getEmail(), u.getFullName(), u.isActive(),
                    u.getCreatedDate(), u.getUpdatedDate());
        }
    }
}
