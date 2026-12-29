package com.cloudvault.auth;

import com.cloudvault.domain.enums.ProviderType;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {}

    public record RegisterRequest(
            @NotBlank @Size(min = 2, max = 120) String name,
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Size(min = 8, max = 128) String password
    ) {}

    public record LoginRequest(
            @NotBlank @Email String email,
            @NotBlank String password
    ) {}

    public record RefreshRequest(
            @NotBlank String refreshToken
    ) {}

    public record LogoutRequest(
            String refreshToken
    ) {}

    public record UserProfileResponse(
            UUID id,
            String name,
            String email,
            String role,
            Instant createdAt
    ) {}

    public record AuthResponse(
            String accessToken,
            String refreshToken,
            long expiresInSeconds,
            UserProfileResponse user
    ) {}

    public record UpdateProfileRequest(
            @NotBlank @Size(min = 2, max = 120) String name
    ) {}

    public record ChangePasswordRequest(
            @NotBlank String currentPassword,
            @NotBlank @Size(min = 8, max = 128) String newPassword
    ) {}

    public record DeleteAccountRequest(
            @NotBlank String confirmPassword
    ) {}

    public record UserSettingsResponse(
            String theme,
            ProviderType defaultStorageProvider
    ) {}

    public record UpdateSettingsRequest(
            @NotBlank String theme,
            ProviderType defaultStorageProvider
    ) {}
}
