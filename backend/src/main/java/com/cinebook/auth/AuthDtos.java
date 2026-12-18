package com.cinebook.auth;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.nio.charset.StandardCharsets;
import java.util.List;

public final class AuthDtos {
    private AuthDtos() {}

    public interface PasswordInput {
        String password();

        @JsonIgnore
        @AssertTrue(message = "Password exceeds the BCrypt limit of 72 UTF-8 bytes.")
        default boolean isPasswordWithinLimit() {
            return password() == null || password().getBytes(StandardCharsets.UTF_8).length <= 72;
        }
    }

    public record RegisterRequest(
            @NotBlank @Size(max = 64) String username,
            @NotBlank @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) String password,
            @NotBlank @Size(max = 120) String fullName,
            @Email @Size(max = 254) String email
    ) implements PasswordInput {
        public RegisterRequest {
            username = username == null ? null : username.trim();
        }

        @Override
        public String toString() {
            return "RegisterRequest[credentials redacted]";
        }
    }

    public record LoginRequest(
            @NotBlank @Size(max = 64) String username,
            @NotBlank @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) String password
    ) implements PasswordInput {
        public LoginRequest {
            username = username == null ? null : username.trim();
        }

        @Override
        public String toString() {
            return "LoginRequest[credentials redacted]";
        }
    }

    public record RegisterResponse(int userId, String username, String fullName, List<Role> roles) {}
    public record Identity(int userId, String username, List<Role> roles) {}
    public record CsrfResponse(String headerName, String token) {}
}
