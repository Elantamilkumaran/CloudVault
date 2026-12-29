package com.cloudvault.auth;

import com.cloudvault.auth.AuthDtos.AuthResponse;
import com.cloudvault.auth.AuthDtos.ChangePasswordRequest;
import com.cloudvault.auth.AuthDtos.DeleteAccountRequest;
import com.cloudvault.auth.AuthDtos.LoginRequest;
import com.cloudvault.auth.AuthDtos.RefreshRequest;
import com.cloudvault.auth.AuthDtos.RegisterRequest;
import com.cloudvault.auth.AuthDtos.UpdateProfileRequest;
import com.cloudvault.auth.AuthDtos.UpdateSettingsRequest;
import com.cloudvault.auth.AuthDtos.UserProfileResponse;
import com.cloudvault.auth.AuthDtos.UserSettingsResponse;
import com.cloudvault.common.exception.BadRequestException;
import com.cloudvault.common.exception.ResourceNotFoundException;
import com.cloudvault.domain.entity.RefreshTokenEntity;
import com.cloudvault.domain.entity.UserEntity;
import com.cloudvault.domain.entity.UserSettingsEntity;
import com.cloudvault.domain.repository.RefreshTokenRepository;
import com.cloudvault.domain.repository.UserRepository;
import com.cloudvault.domain.repository.UserSettingsRepository;
import com.cloudvault.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final UserSettingsRepository userSettingsRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository,
                       RefreshTokenRepository refreshTokenRepository,
                       UserSettingsRepository userSettingsRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.userSettingsRepository = userSettingsRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new BadRequestException("An account with this email already exists.");
        }

        UserEntity user = new UserEntity();
        user.setName(request.name().trim());
        user.setEmail(normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setRole("USER");
        userRepository.save(user);

        UserSettingsEntity settings = new UserSettingsEntity();
        settings.setUserId(user.getId());
        settings.setTheme("dark");
        userSettingsRepository.save(settings);

        return issueTokens(user);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        UserEntity user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new BadRequestException("Invalid email or password."));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new BadRequestException("Invalid email or password.");
        }
        return issueTokens(user);
    }

    @Transactional
    public AuthResponse refresh(RefreshRequest request) {
        Instant now = Instant.now();
        String tokenHash = jwtService.hashToken(request.refreshToken());
        RefreshTokenEntity existing = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new SecurityException("Invalid refresh token."));

        if (!existing.isActive(now)) {
            throw new SecurityException("Refresh token expired or revoked.");
        }
        existing.setRevokedAt(now);
        refreshTokenRepository.save(existing);

        UserEntity user = userRepository.findById(existing.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("User account not found."));
        return issueTokens(user);
    }

    @Transactional
    public void logout(UUID userId, String rawRefreshToken) {
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            String hash = jwtService.hashToken(rawRefreshToken);
            refreshTokenRepository.findByTokenHash(hash).ifPresent(token -> {
                if (token.getUserId().equals(userId) && token.getRevokedAt() == null) {
                    token.setRevokedAt(Instant.now());
                    refreshTokenRepository.save(token);
                }
            });
        } else {
            refreshTokenRepository.revokeAllForUser(userId, Instant.now());
        }
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getProfile(UUID userId) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));
        return toProfile(user);
    }

    @Transactional
    public UserProfileResponse updateProfile(UUID userId, UpdateProfileRequest request) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));
        user.setName(request.name().trim());
        userRepository.save(user);
        return toProfile(user);
    }

    @Transactional
    public void changePassword(UUID userId, ChangePasswordRequest request) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BadRequestException("Current password is incorrect.");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
        refreshTokenRepository.revokeAllForUser(userId, Instant.now());
    }

    @Transactional
    public void deleteAccount(UUID userId, DeleteAccountRequest request) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));
        if (!passwordEncoder.matches(request.confirmPassword(), user.getPasswordHash())) {
            throw new BadRequestException("Password confirmation does not match.");
        }
        userRepository.delete(user);
    }

    @Transactional(readOnly = true)
    public UserSettingsResponse getSettings(UUID userId) {
        UserSettingsEntity settings = userSettingsRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User settings not found."));
        return new UserSettingsResponse(settings.getTheme(), settings.getDefaultStorageProvider());
    }

    @Transactional
    public UserSettingsResponse updateSettings(UUID userId, UpdateSettingsRequest request) {
        String theme = request.theme().trim().toLowerCase(Locale.ROOT);
        if (!theme.equals("dark") && !theme.equals("light")) {
            throw new BadRequestException("Theme must be 'dark' or 'light'.");
        }
        UserSettingsEntity settings = userSettingsRepository.findByUserId(userId)
                .orElseGet(() -> {
                    UserSettingsEntity created = new UserSettingsEntity();
                    created.setUserId(userId);
                    return created;
                });
        settings.setTheme(theme);
        settings.setDefaultStorageProvider(request.defaultStorageProvider());
        userSettingsRepository.save(settings);
        return new UserSettingsResponse(settings.getTheme(), settings.getDefaultStorageProvider());
    }

    private AuthResponse issueTokens(UserEntity user) {
        String accessToken = jwtService.generateAccessToken(user.getId(), user.getEmail(), user.getRole());
        String rawRefreshToken = jwtService.generateOpaqueRefreshToken();

        RefreshTokenEntity refreshEntity = new RefreshTokenEntity();
        refreshEntity.setUserId(user.getId());
        refreshEntity.setTokenHash(jwtService.hashToken(rawRefreshToken));
        refreshEntity.setExpiresAt(Instant.now().plusSeconds(jwtService.getRefreshExpirationSeconds()));
        refreshTokenRepository.save(refreshEntity);

        return new AuthResponse(
                accessToken,
                rawRefreshToken,
                jwtService.getAccessExpirationSeconds(),
                toProfile(user)
        );
    }

    private UserProfileResponse toProfile(UserEntity user) {
        return new UserProfileResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole(),
                user.getCreatedAt()
        );
    }
}
