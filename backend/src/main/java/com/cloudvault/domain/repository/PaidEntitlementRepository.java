package com.cloudvault.domain.repository;

import com.cloudvault.domain.entity.PaidEntitlementEntity;
import com.cloudvault.domain.entity.PaymentVerificationAuditEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaidEntitlementRepository extends JpaRepository<PaidEntitlementEntity, UUID> {
    List<PaidEntitlementEntity> findAllByUserIdAndStorageConnectionId(UUID userId, UUID storageConnectionId);
}
