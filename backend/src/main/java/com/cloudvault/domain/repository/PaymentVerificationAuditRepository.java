package com.cloudvault.domain.repository;

import com.cloudvault.domain.entity.PaymentVerificationAuditEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PaymentVerificationAuditRepository extends JpaRepository<PaymentVerificationAuditEntity, UUID> {
    Optional<PaymentVerificationAuditEntity> findByPaymentReference(String paymentReference);
}
