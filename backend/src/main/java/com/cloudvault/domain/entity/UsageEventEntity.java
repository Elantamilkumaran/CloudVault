package com.cloudvault.domain.entity;

import com.cloudvault.domain.enums.OperationType;
import com.cloudvault.domain.enums.RequestClass;
import com.cloudvault.domain.enums.ResourceType;
import com.cloudvault.domain.enums.UsageEventStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "usage_events")
public class UsageEventEntity {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "storage_connection_id", nullable = false)
    private UUID storageConnectionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "operation_type", nullable = false, length = 64)
    private OperationType operationType;

    @Enumerated(EnumType.STRING)
    @Column(name = "resource_type", nullable = false, length = 32)
    private ResourceType resourceType;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_class", nullable = false, length = 64)
    private RequestClass requestClass;

    @Column(nullable = false)
    private long quantity;

    @Column(name = "operation_id", nullable = false, length = 128)
    private String operationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private UsageEventStatus status;

    @Column(name = "block_reason", length = 1024)
    private String blockReason;

    @Column(nullable = false)
    private Instant timestamp;

    @PrePersist
    void onCreate() {
        if (id == null) id = UUID.randomUUID();
        if (timestamp == null) timestamp = Instant.now();
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public UUID getStorageConnectionId() { return storageConnectionId; }
    public void setStorageConnectionId(UUID storageConnectionId) { this.storageConnectionId = storageConnectionId; }
    public OperationType getOperationType() { return operationType; }
    public void setOperationType(OperationType operationType) { this.operationType = operationType; }
    public ResourceType getResourceType() { return resourceType; }
    public void setResourceType(ResourceType resourceType) { this.resourceType = resourceType; }
    public RequestClass getRequestClass() { return requestClass; }
    public void setRequestClass(RequestClass requestClass) { this.requestClass = requestClass; }
    public long getQuantity() { return quantity; }
    public void setQuantity(long quantity) { this.quantity = quantity; }
    public String getOperationId() { return operationId; }
    public void setOperationId(String operationId) { this.operationId = operationId; }
    public UsageEventStatus getStatus() { return status; }
    public void setStatus(UsageEventStatus status) { this.status = status; }
    public String getBlockReason() { return blockReason; }
    public void setBlockReason(String blockReason) { this.blockReason = blockReason; }
    public Instant getTimestamp() { return timestamp; }
    public void setTimestamp(Instant timestamp) { this.timestamp = timestamp; }
}
