package com.cloudvault.cost;

import com.cloudvault.domain.enums.OperationType;
import com.cloudvault.domain.enums.ProviderType;

import java.time.Instant;
import java.util.UUID;

public record CostReservationTicket(
        String operationId,
        String idempotencyKey,
        UUID userId,
        UUID storageConnectionId,
        ProviderType provider,
        OperationType operationType,
        long reservedStorageBytes,
        long reservedBandwidthBytes,
        long remainingSafeStorageAfterReservation,
        Instant expiresAt
) {}
