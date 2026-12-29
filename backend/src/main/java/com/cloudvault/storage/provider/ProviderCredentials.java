package com.cloudvault.storage.provider;

import com.cloudvault.domain.enums.ProviderType;

/**
 * In-memory decrypted provider credentials. Never log or serialize in API responses.
 */
public record ProviderCredentials(
        ProviderType provider,
        String bucketName,
        String endpoint,
        String region,
        String accessKeyId,
        String secretAccessKey
) {
    @Override
    public String toString() {
        return "ProviderCredentials[provider=" + provider + ", bucket=" + bucketName + ", region=" + region + ", secret=***REDACTED***]";
    }
}
