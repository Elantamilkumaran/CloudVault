package com.cloudvault.common.exception;

import com.cloudvault.domain.enums.RequestClass;
import com.cloudvault.domain.enums.ResourceType;

import java.util.UUID;

public class CostProtectionBlockedException extends RuntimeException {

    private final String reasonCode;
    private final UUID connectionId;
    private final ResourceType resourceType;
    private final RequestClass requestClass;
    private final long requestedAmount;
    private final long remainingSafeAllowance;

    public CostProtectionBlockedException(
            String reasonCode,
            String message,
            UUID connectionId,
            ResourceType resourceType,
            RequestClass requestClass,
            long requestedAmount,
            long remainingSafeAllowance) {
        super(message);
        this.reasonCode = reasonCode;
        this.connectionId = connectionId;
        this.resourceType = resourceType;
        this.requestClass = requestClass;
        this.requestedAmount = requestedAmount;
        this.remainingSafeAllowance = remainingSafeAllowance;
    }

    public String getReasonCode() { return reasonCode; }
    public UUID getConnectionId() { return connectionId; }
    public ResourceType getResourceType() { return resourceType; }
    public RequestClass getRequestClass() { return requestClass; }
    public long getRequestedAmount() { return requestedAmount; }
    public long getRemainingSafeAllowance() { return remainingSafeAllowance; }
}
