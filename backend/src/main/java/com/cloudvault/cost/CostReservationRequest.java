package com.cloudvault.cost;

import com.cloudvault.domain.enums.OperationType;
import com.cloudvault.domain.enums.RequestClass;

import java.util.Map;
import java.util.UUID;

public record CostReservationRequest(
        UUID userId,
        UUID storageConnectionId,
        String operationId,
        String idempotencyKey,
        OperationType operationType,
        long storageBytesDelta,
        long bandwidthBytesDelta,
        Map<RequestClass, Long> requestCounts
) {
    public static CostReservationRequest forSingleRequest(UUID userId,
                                                          UUID connectionId,
                                                          String operationId,
                                                          String idempotencyKey,
                                                          OperationType operationType,
                                                          RequestClass requestClass,
                                                          long storageBytesDelta,
                                                          long bandwidthBytesDelta) {
        return new CostReservationRequest(
                userId,
                connectionId,
                operationId,
                idempotencyKey,
                operationType,
                storageBytesDelta,
                bandwidthBytesDelta,
                Map.of(requestClass, 1L)
        );
    }
}
