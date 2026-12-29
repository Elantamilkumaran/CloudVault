package com.cloudvault.connection;

import com.cloudvault.domain.enums.ConnectionStatus;
import com.cloudvault.domain.enums.CostProtectionMode;
import com.cloudvault.domain.enums.ProviderType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class ConnectionDtos {

    private ConnectionDtos() {}

    public record AllowanceConfig(
            @Min(1) long freeStorageBytes,
            @Min(0) long storageSafetyReserveBytes,
            @Min(1) long freeBandwidthBytes,
            @Min(0) long bandwidthSafetyReserveBytes,
            @Min(1) long freeReadRequests,
            @Min(0) long readRequestsSafetyReserve,
            @Min(1) long freeWriteListRequests,
            @Min(0) long writeListRequestsSafetyReserve,
            @Min(1) long freeDeleteRequests,
            @Min(0) long deleteRequestsSafetyReserve,
            String allowanceSource,
            String verificationNotes
    ) {}

    public record CreateConnectionRequest(
            @NotNull ProviderType provider,
            @NotBlank @Size(max = 120) String connectionName,
            @NotBlank @Size(max = 255) String bucketName,
            @NotBlank @Size(max = 512) String endpoint,
            @NotBlank @Size(max = 64) String region,
            @NotBlank String accessKeyId,
            @NotBlank String secretAccessKey,
            boolean dedicatedBucketConfirmed,
            AllowanceConfig initialAllowances
    ) {}

    public record RotateCredentialsRequest(
            @NotBlank String accessKeyId,
            @NotBlank String secretAccessKey
    ) {}

    public record ConnectionResponse(
            UUID id,
            ProviderType provider,
            String connectionName,
            String bucketName,
            String endpoint,
            String region,
            ConnectionStatus connectionStatus,
            CostProtectionMode costProtectionMode,
            boolean dedicatedBucketConfirmed,
            Instant lastInventoryAt,
            Instant lastReconciledAt,
            Instant createdAt
    ) {}

    public record ConnectionTestResponse(
            UUID connectionId,
            boolean reachable,
            String message,
            long inventoriedObjects,
            long inventoriedBytes,
            CostProtectionMode costProtectionMode
    ) {}
}
