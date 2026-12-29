package com.cloudvault.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "cloudvault")
public record CloudVaultProperties(
        SecurityProperties security,
        CostProtectionProperties costProtection
) {
    public record SecurityProperties(
            String jwtSecret,
            long accessTokenExpirationSeconds,
            long refreshTokenExpirationSeconds,
            String masterEncryptionKeyBase64,
            String corsAllowedOrigins,
            int authRateLimitPerMinute
    ) {}

    public record CostProtectionProperties(
            boolean enabled,
            boolean zeroOverageMode,
            String unknownUsagePolicy,
            String budgetExceededPolicy,
            long staleThresholdSeconds,
            long reservationTtlSeconds,
            long maxSingleUploadBytes,
            long defaultPresignedUrlTtlSeconds
    ) {}
}
