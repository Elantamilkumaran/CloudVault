package com.cloudvault.domain.entity;

import com.cloudvault.domain.enums.EntitlementVerificationStatus;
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
@Table(name = "paid_entitlements")
public class PaidEntitlementEntity {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "storage_connection_id", nullable = false)
    private UUID storageConnectionId;

    @Column(name = "entitlement_type", nullable = false, length = 64)
    private String entitlementType;

    @Column(name = "entitlement_value", nullable = false)
    private long entitlementValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_status", nullable = false, length = 32)
    private EntitlementVerificationStatus verificationStatus;

    @Column(name = "payment_audit_id")
    private UUID paymentAuditId;

    @Column(name = "effective_at")
    private Instant effectiveAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (id == null) id = UUID.randomUUID();
        if (createdAt == null) createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public UUID getStorageConnectionId() { return storageConnectionId; }
    public void setStorageConnectionId(UUID storageConnectionId) { this.storageConnectionId = storageConnectionId; }
    public String getEntitlementType() { return entitlementType; }
    public void setEntitlementType(String entitlementType) { this.entitlementType = entitlementType; }
    public long getEntitlementValue() { return entitlementValue; }
    public void setEntitlementValue(long entitlementValue) { this.entitlementValue = entitlementValue; }
    public EntitlementVerificationStatus getVerificationStatus() { return verificationStatus; }
    public void setVerificationStatus(EntitlementVerificationStatus verificationStatus) { this.verificationStatus = verificationStatus; }
    public UUID getPaymentAuditId() { return paymentAuditId; }
    public void setPaymentAuditId(UUID paymentAuditId) { this.paymentAuditId = paymentAuditId; }
    public Instant getEffectiveAt() { return effectiveAt; }
    public void setEffectiveAt(Instant effectiveAt) { this.effectiveAt = effectiveAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    public Instant getCreatedAt() { return createdAt; }
}
