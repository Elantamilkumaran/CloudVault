package com.cloudvault.domain.entity;

import com.cloudvault.domain.enums.ConnectionStatus;
import com.cloudvault.domain.enums.CostProtectionMode;
import com.cloudvault.domain.enums.ProviderType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "storage_connections")
public class StorageConnectionEntity {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ProviderType provider;

    @Column(name = "connection_name", nullable = false, length = 120)
    private String connectionName;

    @Column(name = "bucket_name", nullable = false, length = 255)
    private String bucketName;

    @Column(nullable = false, length = 512)
    private String endpoint;

    @Column(nullable = false, length = 64)
    private String region;

    @Column(name = "encrypted_credentials", nullable = false, columnDefinition = "TEXT")
    private String encryptedCredentials;

    @Enumerated(EnumType.STRING)
    @Column(name = "connection_status", nullable = false, length = 32)
    private ConnectionStatus connectionStatus = ConnectionStatus.PENDING_VERIFICATION;

    @Enumerated(EnumType.STRING)
    @Column(name = "cost_protection_mode", nullable = false, length = 32)
    private CostProtectionMode costProtectionMode = CostProtectionMode.RESTRICTED;

    @Column(name = "dedicated_bucket_confirmed", nullable = false)
    private boolean dedicatedBucketConfirmed;

    @Column(name = "last_inventory_at")
    private Instant lastInventoryAt;

    @Column(name = "last_reconciled_at")
    private Instant lastReconciledAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (id == null) id = UUID.randomUUID();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public ProviderType getProvider() { return provider; }
    public void setProvider(ProviderType provider) { this.provider = provider; }
    public String getConnectionName() { return connectionName; }
    public void setConnectionName(String connectionName) { this.connectionName = connectionName; }
    public String getBucketName() { return bucketName; }
    public void setBucketName(String bucketName) { this.bucketName = bucketName; }
    public String getEndpoint() { return endpoint; }
    public void setEndpoint(String endpoint) { this.endpoint = endpoint; }
    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region; }
    public String getEncryptedCredentials() { return encryptedCredentials; }
    public void setEncryptedCredentials(String encryptedCredentials) { this.encryptedCredentials = encryptedCredentials; }
    public ConnectionStatus getConnectionStatus() { return connectionStatus; }
    public void setConnectionStatus(ConnectionStatus connectionStatus) { this.connectionStatus = connectionStatus; }
    public CostProtectionMode getCostProtectionMode() { return costProtectionMode; }
    public void setCostProtectionMode(CostProtectionMode costProtectionMode) { this.costProtectionMode = costProtectionMode; }
    public boolean isDedicatedBucketConfirmed() { return dedicatedBucketConfirmed; }
    public void setDedicatedBucketConfirmed(boolean dedicatedBucketConfirmed) { this.dedicatedBucketConfirmed = dedicatedBucketConfirmed; }
    public Instant getLastInventoryAt() { return lastInventoryAt; }
    public void setLastInventoryAt(Instant lastInventoryAt) { this.lastInventoryAt = lastInventoryAt; }
    public Instant getLastReconciledAt() { return lastReconciledAt; }
    public void setLastReconciledAt(Instant lastReconciledAt) { this.lastReconciledAt = lastReconciledAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
