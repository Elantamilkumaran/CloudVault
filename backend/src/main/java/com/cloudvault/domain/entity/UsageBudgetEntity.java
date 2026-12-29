package com.cloudvault.domain.entity;

import com.cloudvault.domain.enums.BudgetVerificationStatus;
import com.cloudvault.domain.enums.RequestClass;
import com.cloudvault.domain.enums.ResourceType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "usage_budgets")
public class UsageBudgetEntity {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "storage_connection_id", nullable = false)
    private UUID storageConnectionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "resource_type", nullable = false, length = 32)
    private ResourceType resourceType;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_class", nullable = false, length = 64)
    private RequestClass requestClass;

    @Column(name = "verified_limit", nullable = false)
    private long verifiedLimit;

    @Column(name = "recorded_usage", nullable = false)
    private long recordedUsage;

    @Column(name = "provider_reported_usage")
    private Long providerReportedUsage;

    @Column(name = "reserved_usage", nullable = false)
    private long reservedUsage;

    @Column(name = "safety_reserve", nullable = false)
    private long safetyReserve;

    @Column(name = "remaining_safe_allowance", nullable = false)
    private long remainingSafeAllowance;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_status", nullable = false, length = 32)
    private BudgetVerificationStatus verificationStatus = BudgetVerificationStatus.UNVERIFIED;

    @Column(name = "allowance_source", nullable = false, length = 255)
    private String allowanceSource;

    @Column(name = "verification_notes", length = 1024)
    private String verificationNotes;

    @Column(name = "effective_date", nullable = false)
    private Instant effectiveDate;

    @Column(name = "last_verified_at")
    private Instant lastVerifiedAt;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (id == null) id = UUID.randomUUID();
        if (createdAt == null) createdAt = now;
        if (effectiveDate == null) effectiveDate = now;
        updatedAt = now;
        recalculateRemainingSafeAllowance();
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
        recalculateRemainingSafeAllowance();
    }

    public long effectiveRecordedUsage() {
        if (providerReportedUsage == null) {
            return recordedUsage;
        }
        return Math.max(recordedUsage, providerReportedUsage);
    }

    public void recalculateRemainingSafeAllowance() {
        long raw = verifiedLimit - effectiveRecordedUsage() - reservedUsage - safetyReserve;
        this.remainingSafeAllowance = Math.max(0L, raw);
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public UUID getStorageConnectionId() { return storageConnectionId; }
    public void setStorageConnectionId(UUID storageConnectionId) { this.storageConnectionId = storageConnectionId; }
    public ResourceType getResourceType() { return resourceType; }
    public void setResourceType(ResourceType resourceType) { this.resourceType = resourceType; }
    public RequestClass getRequestClass() { return requestClass; }
    public void setRequestClass(RequestClass requestClass) { this.requestClass = requestClass; }
    public long getVerifiedLimit() { return verifiedLimit; }
    public void setVerifiedLimit(long verifiedLimit) { this.verifiedLimit = verifiedLimit; }
    public long getRecordedUsage() { return recordedUsage; }
    public void setRecordedUsage(long recordedUsage) { this.recordedUsage = recordedUsage; }
    public Long getProviderReportedUsage() { return providerReportedUsage; }
    public void setProviderReportedUsage(Long providerReportedUsage) { this.providerReportedUsage = providerReportedUsage; }
    public long getReservedUsage() { return reservedUsage; }
    public void setReservedUsage(long reservedUsage) { this.reservedUsage = reservedUsage; }
    public long getSafetyReserve() { return safetyReserve; }
    public void setSafetyReserve(long safetyReserve) { this.safetyReserve = safetyReserve; }
    public long getRemainingSafeAllowance() { return remainingSafeAllowance; }
    public void setRemainingSafeAllowance(long remainingSafeAllowance) { this.remainingSafeAllowance = remainingSafeAllowance; }
    public BudgetVerificationStatus getVerificationStatus() { return verificationStatus; }
    public void setVerificationStatus(BudgetVerificationStatus verificationStatus) { this.verificationStatus = verificationStatus; }
    public String getAllowanceSource() { return allowanceSource; }
    public void setAllowanceSource(String allowanceSource) { this.allowanceSource = allowanceSource; }
    public String getVerificationNotes() { return verificationNotes; }
    public void setVerificationNotes(String verificationNotes) { this.verificationNotes = verificationNotes; }
    public Instant getEffectiveDate() { return effectiveDate; }
    public void setEffectiveDate(Instant effectiveDate) { this.effectiveDate = effectiveDate; }
    public Instant getLastVerifiedAt() { return lastVerifiedAt; }
    public void setLastVerifiedAt(Instant lastVerifiedAt) { this.lastVerifiedAt = lastVerifiedAt; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
