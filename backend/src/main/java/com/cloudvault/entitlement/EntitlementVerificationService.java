package com.cloudvault.entitlement;

import com.cloudvault.common.exception.BadRequestException;
import com.cloudvault.common.exception.ResourceNotFoundException;
import com.cloudvault.domain.entity.PaidEntitlementEntity;
import com.cloudvault.domain.entity.PaymentVerificationAuditEntity;
import com.cloudvault.domain.entity.UsageBudgetEntity;
import com.cloudvault.domain.enums.BudgetVerificationStatus;
import com.cloudvault.domain.enums.EntitlementVerificationStatus;
import com.cloudvault.domain.enums.RequestClass;
import com.cloudvault.domain.enums.ResourceType;
import com.cloudvault.domain.repository.PaidEntitlementRepository;
import com.cloudvault.domain.repository.PaymentVerificationAuditRepository;
import com.cloudvault.domain.repository.StorageConnectionRepository;
import com.cloudvault.domain.repository.UsageBudgetRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Manages verified paid entitlements. Never trusts frontend-supplied payment claims or limits.
 */
@Service
public class EntitlementVerificationService {

    private final PaidEntitlementRepository entitlementRepository;
    private final PaymentVerificationAuditRepository auditRepository;
    private final StorageConnectionRepository connectionRepository;
    private final UsageBudgetRepository budgetRepository;

    public EntitlementVerificationService(PaidEntitlementRepository entitlementRepository,
                                          PaymentVerificationAuditRepository auditRepository,
                                          StorageConnectionRepository connectionRepository,
                                          UsageBudgetRepository budgetRepository) {
        this.entitlementRepository = entitlementRepository;
        this.auditRepository = auditRepository;
        this.connectionRepository = connectionRepository;
        this.budgetRepository = budgetRepository;
    }

    @Transactional(readOnly = true)
    public List<PaidEntitlementEntity> getEntitlements(UUID userId, UUID connectionId) {
        connectionRepository.findByIdAndUserId(connectionId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Storage connection not found."));
        return entitlementRepository.findAllByUserIdAndStorageConnectionId(userId, connectionId);
    }

    /**
     * Records a pending or rejected entitlement claim without altering any usage limit.
     */
    @Transactional
    public PaidEntitlementEntity recordUnverifiedClaim(UUID userId,
                                                       UUID connectionId,
                                                       String entitlementType,
                                                       long requestedValue,
                                                       String paymentReference) {
        connectionRepository.findByIdAndUserId(connectionId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Storage connection not found."));

        PaidEntitlementEntity entitlement = new PaidEntitlementEntity();
        entitlement.setUserId(userId);
        entitlement.setStorageConnectionId(connectionId);
        entitlement.setEntitlementType(entitlementType);
        entitlement.setEntitlementValue(Math.max(0L, requestedValue));
        entitlement.setVerificationStatus(EntitlementVerificationStatus.PENDING);
        return entitlementRepository.save(entitlement);
    }

    /**
     * Applies an entitlement ONLY after authoritative backend payment verification succeeds.
     */
    @Transactional
    public PaidEntitlementEntity applyVerifiedEntitlement(UUID userId,
                                                          UUID connectionId,
                                                          ResourceType resourceType,
                                                          RequestClass requestClass,
                                                          long newVerifiedLimit,
                                                          String paymentReference,
                                                          String verificationSource,
                                                          String rawProviderPayload,
                                                          boolean providerVerifiedSuccess) {
        connectionRepository.findByIdAndUserId(connectionId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Storage connection not found."));

        if (auditRepository.findByPaymentReference(paymentReference).isPresent()) {
            throw new BadRequestException("Duplicate payment verification reference.");
        }

        PaymentVerificationAuditEntity audit = new PaymentVerificationAuditEntity();
        audit.setUserId(userId);
        audit.setPaymentReference(paymentReference);
        audit.setVerificationSource(verificationSource);
        audit.setRawPayloadHash(sha256(rawProviderPayload));
        audit.setVerificationStatus(providerVerifiedSuccess
                ? EntitlementVerificationStatus.VERIFIED
                : EntitlementVerificationStatus.REJECTED);
        audit.setVerifiedAt(Instant.now());
        auditRepository.save(audit);

        PaidEntitlementEntity entitlement = new PaidEntitlementEntity();
        entitlement.setUserId(userId);
        entitlement.setStorageConnectionId(connectionId);
        entitlement.setEntitlementType(resourceType.name() + ":" + requestClass.name());
        entitlement.setEntitlementValue(newVerifiedLimit);
        entitlement.setPaymentAuditId(audit.getId());
        entitlement.setVerificationStatus(audit.getVerificationStatus());
        if (providerVerifiedSuccess) {
            entitlement.setEffectiveAt(Instant.now());
        }
        entitlementRepository.save(entitlement);

        if (providerVerifiedSuccess) {
            UsageBudgetEntity budget = budgetRepository
                    .findByStorageConnectionIdAndResourceTypeAndRequestClass(connectionId, resourceType, requestClass)
                    .orElseThrow(() -> new ResourceNotFoundException("Target usage budget not found."));
            if (!budget.getUserId().equals(userId)) {
                throw new SecurityException("Budget ownership mismatch.");
            }
            budget.setVerifiedLimit(newVerifiedLimit);
            budget.setAllowanceSource("VERIFIED_ENTITLEMENT:" + paymentReference);
            budget.setLastVerifiedAt(Instant.now());
            budget.recalculateRemainingSafeAllowance();
            if (budget.getRemainingSafeAllowance() > 0) {
                budget.setVerificationStatus(BudgetVerificationStatus.VERIFIED);
            }
            budgetRepository.save(budget);
        }

        return entitlement;
    }

    private String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((input != null ? input : "").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
