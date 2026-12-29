package com.cloudvault.auth;

import com.cloudvault.auth.AuthDtos.AuthResponse;
import com.cloudvault.auth.AuthDtos.ChangePasswordRequest;
import com.cloudvault.auth.AuthDtos.DeleteAccountRequest;
import com.cloudvault.auth.AuthDtos.LoginRequest;
import com.cloudvault.auth.AuthDtos.LogoutRequest;
import com.cloudvault.auth.AuthDtos.RefreshRequest;
import com.cloudvault.auth.AuthDtos.RegisterRequest;
import com.cloudvault.auth.AuthDtos.UpdateProfileRequest;
import com.cloudvault.auth.AuthDtos.UpdateSettingsRequest;
import com.cloudvault.auth.AuthDtos.UserProfileResponse;
import com.cloudvault.auth.AuthDtos.UserSettingsResponse;
import com.cloudvault.security.SecurityContextHelper;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class AuthController {

    private final AuthService authService;
    private final SecurityContextHelper security;

    public AuthController(AuthService authService, SecurityContextHelper security) {
        this.authService = authService;
        this.security = security;
    }

    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/auth/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/auth/refresh")
    public AuthResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return authService.refresh(request);
    }

    @PostMapping("/auth/logout")
    public Map<String, String> logout(@RequestBody(required = false) LogoutRequest request) {
        var user = security.requireCurrentUser();
        authService.logout(user.userId(), request != null ? request.refreshToken() : null);
        return Map.of("status", "logged_out");
    }

    @GetMapping("/auth/me")
    public UserProfileResponse getProfile() {
        return authService.getProfile(security.requireCurrentUser().userId());
    }

    @PatchMapping("/auth/me")
    public UserProfileResponse updateProfile(@Valid @RequestBody UpdateProfileRequest request) {
        return authService.updateProfile(security.requireCurrentUser().userId(), request);
    }

    @PostMapping("/auth/password")
    public Map<String, String> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        authService.changePassword(security.requireCurrentUser().userId(), request);
        return Map.of("status", "password_updated");
    }

    @DeleteMapping("/auth/account")
    public Map<String, String> deleteAccount(@Valid @RequestBody DeleteAccountRequest request) {
        authService.deleteAccount(security.requireCurrentUser().userId(), request);
        return Map.of("status", "account_deleted");
    }

    @GetMapping("/settings")
    public UserSettingsResponse getSettings() {
        return authService.getSettings(security.requireCurrentUser().userId());
    }

    @PatchMapping("/settings")
    public UserSettingsResponse updateSettings(@Valid @RequestBody UpdateSettingsRequest request) {
        return authService.updateSettings(security.requireCurrentUser().userId(), request);
    }
}
