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
@Table(name = "payment_verification_audit")
public class PaymentVerificationAuditEntity {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "payment_reference", nullable = false, unique = true, length = 255)
    private String paymentReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_status", nullable = false, length = 32)
    private EntitlementVerificationStatus verificationStatus;

    @Column(name = "verification_source", nullable = false, length = 128)
    private String verificationSource;

    @Column(name = "raw_payload_hash", nullable = false, length = 128)
    private String rawPayloadHash;

    @Column(name = "verified_at", nullable = false)
    private Instant verifiedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (id == null) id = UUID.randomUUID();
        if (createdAt == null) createdAt = now;
        if (verifiedAt == null) verifiedAt = now;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public String getPaymentReference() { return paymentReference; }
    public void setPaymentReference(String paymentReference) { this.paymentReference = paymentReference; }
    public EntitlementVerificationStatus getVerificationStatus() { return verificationStatus; }
    public void setVerificationStatus(EntitlementVerificationStatus verificationStatus) { this.verificationStatus = verificationStatus; }
    public String getVerificationSource() { return verificationSource; }
    public void setVerificationSource(String verificationSource) { this.verificationSource = verificationSource; }
    public String getRawPayloadHash() { return rawPayloadHash; }
    public void setRawPayloadHash(String rawPayloadHash) { this.rawPayloadHash = rawPayloadHash; }
    public Instant getVerifiedAt() { return verifiedAt; }
    public void setVerifiedAt(Instant verifiedAt) { this.verifiedAt = verifiedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
