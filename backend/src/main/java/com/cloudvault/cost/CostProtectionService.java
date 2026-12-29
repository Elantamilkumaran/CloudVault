package com.cloudvault.cost;

import com.cloudvault.common.exception.CostProtectionBlockedException;
import com.cloudvault.common.exception.CostProtectionSystemException;
import com.cloudvault.config.CloudVaultProperties;
import com.cloudvault.domain.entity.BudgetReservationEntity;
import com.cloudvault.domain.entity.StorageConnectionEntity;
import com.cloudvault.domain.entity.UsageBudgetEntity;
import com.cloudvault.domain.enums.BudgetVerificationStatus;
import com.cloudvault.domain.enums.ConnectionStatus;
import com.cloudvault.domain.enums.CostProtectionMode;
import com.cloudvault.domain.enums.OperationType;
import com.cloudvault.domain.enums.RequestClass;
import com.cloudvault.domain.enums.ReservationStatus;
import com.cloudvault.domain.enums.ResourceType;
import com.cloudvault.domain.enums.UsageEventStatus;
import com.cloudvault.domain.repository.BudgetReservationRepository;
import com.cloudvault.domain.repository.StorageConnectionRepository;
import com.cloudvault.domain.repository.UsageBudgetRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class CostProtectionService {

    private static final Logger log = LoggerFactory.getLogger(CostProtectionService.class);

    private final CloudVaultProperties properties;
    private final StorageConnectionRepository connectionRepository;
    private final UsageBudgetRepository usageBudgetRepository;
    private final BudgetReservationRepository reservationRepository;
    private final UsageAuditService usageAuditService;

    public CostProtectionService(CloudVaultProperties properties,
                                 StorageConnectionRepository connectionRepository,
                                 UsageBudgetRepository usageBudgetRepository,
                                 BudgetReservationRepository reservationRepository,
                                 UsageAuditService usageAuditService) {
        this.properties = properties;
        this.connectionRepository = connectionRepository;
        this.usageBudgetRepository = usageBudgetRepository;
        this.reservationRepository = reservationRepository;
        this.usageAuditService = usageAuditService;
    }

    @Transactional(noRollbackFor = CostProtectionBlockedException.class)
    public CostReservationTicket authorizeAndReserve(CostReservationRequest request) {
        validateConfigurationFailClosed();
        validateRequest(request);

        try {
            StorageConnectionEntity connection = connectionRepository
                    .findByIdAndUserId(request.storageConnectionId(), request.userId())
                    .orElseThrow(() -> blockAndAudit(
                            request,
                            "CONNECTION_NOT_FOUND",
                            "Storage connection not found or not owned by user.",
                            ResourceType.REQUEST_COUNT,
                            RequestClass.STORAGE_TOTAL,
                            1L,
                            0L
                    ));

            boolean isReconcileOp = request.operationType() == OperationType.RECONCILE_USAGE
                    || request.operationType() == OperationType.INVENTORY_BUCKET;
            boolean isTestOp = request.operationType() == OperationType.TEST_CONNECTION;

            if (connection.getConnectionStatus() == ConnectionStatus.DISCONNECTED
                    || (connection.getConnectionStatus() == ConnectionStatus.ERROR && !isTestOp)) {
                throw blockAndAudit(
                        request,
                        "CONNECTION_INACTIVE",
                        "Storage connection is not active (" + connection.getConnectionStatus() + ").",
                        ResourceType.REQUEST_COUNT,
                        RequestClass.STORAGE_TOTAL,
                        1L,
                        0L
                );
            }

            if (!isReconcileOp && !isTestOp && connection.getCostProtectionMode() == CostProtectionMode.BLOCKED) {
                throw blockAndAudit(
                        request,
                        "CONNECTION_COST_BLOCKED",
                        "Connection is currently blocked by strict cost protection.",
                        ResourceType.STORAGE_BYTES,
                        RequestClass.STORAGE_TOTAL,
                        request.storageBytesDelta(),
                        0L
                );
            }

            List<BudgetReservationEntity> existingByIdem = reservationRepository
                    .findAllByIdempotencyKeyAndStorageConnectionId(request.idempotencyKey(), request.storageConnectionId());
            if (!existingByIdem.isEmpty()) {
                throw blockAndAudit(
                        request,
                        "IDEMPOTENCY_KEY_ALREADY_USED",
                        "Operation blocked: duplicate idempotency key cannot bypass reservation controls.",
                        ResourceType.REQUEST_COUNT,
                        RequestClass.STORAGE_TOTAL,
                        1L,
                        0L
                );
            }

            List<UsageBudgetEntity> budgets = usageBudgetRepository
                    .findAllForUpdateByConnectionAndUser(request.storageConnectionId(), request.userId());

            if (budgets.isEmpty()) {
                throw blockAndAudit(
                        request,
                        "ALLOWANCE_UNCONFIGURED",
                        "No verified usage allowances are configured for this storage connection.",
                        ResourceType.STORAGE_BYTES,
                        RequestClass.STORAGE_TOTAL,
                        request.storageBytesDelta(),
                        0L
                );
            }

            List<RequiredDeduction> deductions = buildDeductions(request);
            Instant now = Instant.now();
            long staleSeconds = Math.max(60L, properties.costProtection().staleThresholdSeconds());

            List<BudgetMatch> matchedBudgets = new ArrayList<>();
            long remainingSafeStorageAfter = 0L;

            for (RequiredDeduction deduction : deductions) {
                UsageBudgetEntity budget = findBudget(budgets, deduction.resourceType(), deduction.requestClass())
                        .orElseThrow(() -> blockAndAudit(
                                request,
                                "BUDGET_NOT_CONFIGURED",
                                "Missing verified budget for " + deduction.resourceType() + " (" + deduction.requestClass() + ").",
                                deduction.resourceType(),
                                deduction.requestClass(),
                                deduction.amount(),
                                0L
                        ));

                boolean allowStaleForRecovery = (isReconcileOp || isTestOp)
                        && (budget.getVerificationStatus() == BudgetVerificationStatus.VERIFIED
                        || budget.getVerificationStatus() == BudgetVerificationStatus.STALE);
                if (!allowStaleForRecovery) {
                    if (budget.getVerificationStatus() != BudgetVerificationStatus.VERIFIED) {
                        throw blockAndAudit(
                                request,
                                "USAGE_STATUS_" + budget.getVerificationStatus().name(),
                                "Operation blocked because " + deduction.resourceType() + " (" + deduction.requestClass()
                                        + ") verification status is " + budget.getVerificationStatus() + ".",
                                deduction.resourceType(),
                                deduction.requestClass(),
                                deduction.amount(),
                                0L
                        );
                    }
                    if (budget.getLastVerifiedAt() == null
                            || budget.getLastVerifiedAt().plusSeconds(staleSeconds).isBefore(now)) {
                        budget.setVerificationStatus(BudgetVerificationStatus.STALE);
                        budget.recalculateRemainingSafeAllowance();
                        usageBudgetRepository.save(budget);
                        connection.setCostProtectionMode(CostProtectionMode.USAGE_UNKNOWN);
                        connectionRepository.save(connection);
                        throw blockAndAudit(
                                request,
                                "USAGE_DATA_STALE",
                                "Operation blocked because usage data for " + deduction.resourceType() + " ("
                                        + deduction.requestClass() + ") is stale and requires reconciliation.",
                                deduction.resourceType(),
                                deduction.requestClass(),
                                deduction.amount(),
                                0L
                        );
                    }
                }

                long effectiveUsed = budget.effectiveRecordedUsage();
                long safeAvailable = budget.getVerifiedLimit()
                        - effectiveUsed
                        - budget.getReservedUsage()
                        - budget.getSafetyReserve();
                long safeAvailableClamped = Math.max(0L, safeAvailable);

                if (deduction.amount() > safeAvailableClamped || safeAvailable <= 0L) {
                    throw blockAndAudit(
                            request,
                            "BUDGET_EXCEEDED",
                            "Operation blocked by strict cost protection: requested " + deduction.amount()
                                    + " for " + deduction.resourceType() + " (" + deduction.requestClass()
                                    + "), but safe remaining allowance is only " + safeAvailableClamped + ".",
                            deduction.resourceType(),
                            deduction.requestClass(),
                            deduction.amount(),
                            safeAvailableClamped
                    );
                }
                matchedBudgets.add(new BudgetMatch(budget, deduction));
            }

            Instant expiresAt = now.plusSeconds(Math.max(30L, properties.costProtection().reservationTtlSeconds()));
            for (BudgetMatch match : matchedBudgets) {
                UsageBudgetEntity budget = match.budget();
                RequiredDeduction deduction = match.deduction();

                budget.setReservedUsage(budget.getReservedUsage() + deduction.amount());
                budget.recalculateRemainingSafeAllowance();
                usageBudgetRepository.save(budget);

                if (deduction.resourceType() == ResourceType.STORAGE_BYTES) {
                    remainingSafeStorageAfter = budget.getRemainingSafeAllowance();
                }

                BudgetReservationEntity reservation = new BudgetReservationEntity();
                reservation.setUserId(request.userId());
                reservation.setStorageConnectionId(request.storageConnectionId());
                reservation.setOperationId(request.operationId());
                reservation.setIdempotencyKey(request.idempotencyKey());
                reservation.setResourceType(deduction.resourceType());
                reservation.setRequestClass(deduction.requestClass());
                reservation.setReservedAmount(deduction.amount());
                reservation.setReservationStatus(ReservationStatus.RESERVED);
                reservation.setExpiresAt(expiresAt);
                reservationRepository.save(reservation);

                usageAuditService.recordEvent(
                        request.userId(),
                        request.storageConnectionId(),
                        request.operationType(),
                        deduction.resourceType(),
                        deduction.requestClass(),
                        deduction.amount(),
                        request.operationId(),
                        UsageEventStatus.ALLOWED,
                        null
                );
            }

            if (request.storageBytesDelta() == 0L) {
                remainingSafeStorageAfter = findBudget(budgets, ResourceType.STORAGE_BYTES, RequestClass.STORAGE_TOTAL)
                        .map(UsageBudgetEntity::getRemainingSafeAllowance)
                        .orElse(0L);
            }

            updateConnectionProtectionMode(connection, budgets);

            return new CostReservationTicket(
                    request.operationId(),
                    request.idempotencyKey(),
                    request.userId(),
                    request.storageConnectionId(),
                    connection.getProvider(),
                    request.operationType(),
                    request.storageBytesDelta(),
                    request.bandwidthBytesDelta(),
                    remainingSafeStorageAfter,
                    expiresAt
            );
        } catch (CostProtectionBlockedException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Cost protection system failure during authorization (fail-closed): {}", ex.getClass().getSimpleName());
            throw new CostProtectionSystemException("Cost protection subsystem unavailable; operation blocked fail-closed.", ex);
        }
    }

    @Transactional
    public void commitReservation(String operationId,
                                  UUID userId,
                                  long actualStorageBytes,
                                  long actualBandwidthBytes,
                                  Map<RequestClass, Long> actualRequestCounts) {
        try {
            List<BudgetReservationEntity> reservations = reservationRepository.findAllByOperationIdForUpdate(operationId);
            if (reservations.isEmpty()) {
                return;
            }
            UUID connectionId = reservations.getFirst().getStorageConnectionId();
            List<UsageBudgetEntity> budgets = usageBudgetRepository.findAllForUpdateByConnectionAndUser(connectionId, userId);

            for (BudgetReservationEntity reservation : reservations) {
                if (reservation.getReservationStatus() != ReservationStatus.RESERVED) {
                    continue;
                }
                if (!reservation.getUserId().equals(userId)) {
                    throw new SecurityException("Reservation ownership mismatch");
                }
                long actualAmount = resolveActualAmount(reservation, actualStorageBytes, actualBandwidthBytes, actualRequestCounts);
                UsageBudgetEntity budget = findBudget(budgets, reservation.getResourceType(), reservation.getRequestClass())
                        .orElseThrow(() -> new CostProtectionSystemException("Budget missing during commit"));

                budget.setReservedUsage(Math.max(0L, budget.getReservedUsage() - reservation.getReservedAmount()));
                budget.setRecordedUsage(budget.getRecordedUsage() + actualAmount);
                budget.recalculateRemainingSafeAllowance();
                usageBudgetRepository.save(budget);

                reservation.setActualAmount(actualAmount);
                reservation.setReservationStatus(ReservationStatus.COMMITTED);
                reservationRepository.save(reservation);

                usageAuditService.recordEvent(
                        userId,
                        connectionId,
                        OperationType.RECONCILE_USAGE,
                        reservation.getResourceType(),
                        reservation.getRequestClass(),
                        actualAmount,
                        operationId,
                        UsageEventStatus.SUCCEEDED,
                        null
                );
            }
            connectionRepository.findByIdAndUserId(connectionId, userId)
                    .ifPresent(conn -> updateConnectionProtectionMode(conn, budgets));
        } catch (SecurityException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new CostProtectionSystemException("Failed to commit budget reservation safely", ex);
        }
    }

    @Transactional
    public void releaseReservation(String operationId,
                                   UUID userId,
                                   String failureReason,
                                   long spentBandwidthBytes,
                                   Map<RequestClass, Long> spentRequestCounts) {
        try {
            List<BudgetReservationEntity> reservations = reservationRepository.findAllByOperationIdForUpdate(operationId);
            if (reservations.isEmpty()) {
                return;
            }
            UUID connectionId = reservations.getFirst().getStorageConnectionId();
            List<UsageBudgetEntity> budgets = usageBudgetRepository.findAllForUpdateByConnectionAndUser(connectionId, userId);

            for (BudgetReservationEntity reservation : reservations) {
                if (reservation.getReservationStatus() != ReservationStatus.RESERVED) {
                    continue;
                }
                long spentAmount = switch (reservation.getResourceType()) {
                    case STORAGE_BYTES -> 0L;
                    case BANDWIDTH_BYTES -> Math.max(0L, Math.min(reservation.getReservedAmount(), spentBandwidthBytes));
                    case REQUEST_COUNT -> spentRequestCounts != null
                            ? Math.max(0L, spentRequestCounts.getOrDefault(reservation.getRequestClass(), 0L))
                            : 0L;
                };

                UsageBudgetEntity budget = findBudget(budgets, reservation.getResourceType(), reservation.getRequestClass())
                        .orElse(null);
                if (budget != null) {
                    budget.setReservedUsage(Math.max(0L, budget.getReservedUsage() - reservation.getReservedAmount()));
                    budget.setRecordedUsage(budget.getRecordedUsage() + spentAmount);
                    budget.recalculateRemainingSafeAllowance();
                    usageBudgetRepository.save(budget);
                }

                reservation.setActualAmount(spentAmount);
                reservation.setReservationStatus(spentAmount > 0 ? ReservationStatus.FAILED : ReservationStatus.RELEASED);
                reservationRepository.save(reservation);

                usageAuditService.recordEvent(
                        userId,
                        connectionId,
                        OperationType.RETRY_OPERATION,
                        reservation.getResourceType(),
                        reservation.getRequestClass(),
                        spentAmount,
                        operationId,
                        UsageEventStatus.FAILED,
                        failureReason
                );
            }
            connectionRepository.findByIdAndUserId(connectionId, userId)
                    .ifPresent(conn -> updateConnectionProtectionMode(conn, budgets));
        } catch (Exception ex) {
            log.error("Failed releasing reservation {}: {}", operationId, ex.getMessage());
        }
    }

    @Transactional
    public void reconcileUsage(UUID userId,
                               UUID connectionId,
                               long observedStorageBytes,
                               Long providerReportedStorageBytes,
                               Long providerReportedBandwidthBytes,
                               boolean usageTrustworthy,
                               String notes) {
        StorageConnectionEntity connection = connectionRepository.findByIdAndUserId(connectionId, userId)
                .orElseThrow(() -> new CostProtectionSystemException("Connection not found for reconciliation"));
        List<UsageBudgetEntity> budgets = usageBudgetRepository.findAllForUpdateByConnectionAndUser(connectionId, userId);
        Instant now = Instant.now();

        for (UsageBudgetEntity budget : budgets) {
            if (!usageTrustworthy) {
                budget.setVerificationStatus(BudgetVerificationStatus.UNKNOWN);
                budget.setVerificationNotes(notes != null ? notes : "Provider usage unavailable; blocking potentially billable operations.");
                budget.recalculateRemainingSafeAllowance();
                usageBudgetRepository.save(budget);
                continue;
            }

            if (budget.getResourceType() == ResourceType.STORAGE_BYTES) {
                budget.setRecordedUsage(Math.max(budget.getRecordedUsage(), observedStorageBytes));
                if (providerReportedStorageBytes != null) {
                    budget.setProviderReportedUsage(providerReportedStorageBytes);
                    if (providerReportedStorageBytes > budget.getRecordedUsage()) {
                        budget.setRecordedUsage(providerReportedStorageBytes);
                    }
                }
            } else if (budget.getResourceType() == ResourceType.BANDWIDTH_BYTES && providerReportedBandwidthBytes != null) {
                budget.setProviderReportedUsage(providerReportedBandwidthBytes);
                if (providerReportedBandwidthBytes > budget.getRecordedUsage()) {
                    budget.setRecordedUsage(providerReportedBandwidthBytes);
                }
            }

            budget.setLastVerifiedAt(now);
            if (notes != null && !notes.isBlank()) {
                budget.setVerificationNotes(notes);
            }
            budget.recalculateRemainingSafeAllowance();
            if (budget.getRemainingSafeAllowance() <= 0L) {
                budget.setVerificationStatus(BudgetVerificationStatus.BLOCKED);
            } else {
                budget.setVerificationStatus(BudgetVerificationStatus.VERIFIED);
            }
            usageBudgetRepository.save(budget);
        }

        if (usageTrustworthy) {
            connection.setLastReconciledAt(now);
        }
        updateConnectionProtectionMode(connection, budgets);
    }

    @Transactional
    public void recordStorageFreed(UUID userId, UUID connectionId, long freedBytes) {
        if (freedBytes <= 0) {
            return;
        }
        List<UsageBudgetEntity> budgets = usageBudgetRepository.findAllForUpdateByConnectionAndUser(connectionId, userId);
        findBudget(budgets, ResourceType.STORAGE_BYTES, RequestClass.STORAGE_TOTAL).ifPresent(budget -> {
            budget.setRecordedUsage(Math.max(0L, budget.getRecordedUsage() - freedBytes));
            budget.recalculateRemainingSafeAllowance();
            usageBudgetRepository.save(budget);
        });
        connectionRepository.findByIdAndUserId(connectionId, userId)
                .ifPresent(conn -> updateConnectionProtectionMode(conn, budgets));
    }

    @Transactional
    public int expireStaleReservations() {
        Instant now = Instant.now();
        List<BudgetReservationEntity> expired = reservationRepository.findExpiredForUpdate(ReservationStatus.RESERVED, now);
        int count = 0;
        for (BudgetReservationEntity reservation : expired) {
            usageBudgetRepository.findByStorageConnectionIdAndResourceTypeAndRequestClass(
                    reservation.getStorageConnectionId(),
                    reservation.getResourceType(),
                    reservation.getRequestClass()
            ).ifPresent(budget -> {
                budget.setReservedUsage(Math.max(0L, budget.getReservedUsage() - reservation.getReservedAmount()));
                budget.recalculateRemainingSafeAllowance();
                usageBudgetRepository.save(budget);
            });
            reservation.setReservationStatus(ReservationStatus.EXPIRED);
            reservation.setActualAmount(0L);
            reservationRepository.save(reservation);
            count++;
        }
        return count;
    }

    private void validateConfigurationFailClosed() {
        var cfg = properties.costProtection();
        if (cfg == null || !cfg.enabled() || !cfg.zeroOverageMode()) {
            throw new CostProtectionSystemException("Cost protection is disabled or misconfigured; fail-closed blocking active.");
        }
    }

    private void validateRequest(CostReservationRequest request) {
        if (request == null || request.userId() == null || request.storageConnectionId() == null
                || request.operationId() == null || request.operationId().isBlank()
                || request.idempotencyKey() == null || request.idempotencyKey().isBlank()
                || request.operationType() == null
                || request.storageBytesDelta() < 0 || request.bandwidthBytesDelta() < 0) {
            throw new CostProtectionSystemException("Invalid cost-protection authorization request.");
        }
    }

    private List<RequiredDeduction> buildDeductions(CostReservationRequest request) {
        List<RequiredDeduction> deductions = new ArrayList<>();
        if (request.storageBytesDelta() > 0) {
            deductions.add(new RequiredDeduction(ResourceType.STORAGE_BYTES, RequestClass.STORAGE_TOTAL, request.storageBytesDelta()));
        }
        if (request.bandwidthBytesDelta() > 0) {
            deductions.add(new RequiredDeduction(ResourceType.BANDWIDTH_BYTES, RequestClass.BANDWIDTH_EGRESS, request.bandwidthBytesDelta()));
        }
        Map<RequestClass, Long> sorted = new EnumMap<>(RequestClass.class);
        if (request.requestCounts() != null) {
            sorted.putAll(request.requestCounts());
        }
        for (Map.Entry<RequestClass, Long> entry : sorted.entrySet()) {
            if (entry.getValue() != null && entry.getValue() > 0) {
                deductions.add(new RequiredDeduction(ResourceType.REQUEST_COUNT, entry.getKey(), entry.getValue()));
            }
        }
        if (deductions.isEmpty()) {
            throw new CostProtectionSystemException("Operation must declare at least one metered resource or request.");
        }
        return deductions;
    }

    private Optional<UsageBudgetEntity> findBudget(List<UsageBudgetEntity> budgets,
                                                   ResourceType resourceType,
                                                   RequestClass requestClass) {
        return budgets.stream()
                .filter(b -> b.getResourceType() == resourceType && b.getRequestClass() == requestClass)
                .findFirst();
    }

    private long resolveActualAmount(BudgetReservationEntity reservation,
                                     long actualStorageBytes,
                                     long actualBandwidthBytes,
                                     Map<RequestClass, Long> actualRequestCounts) {
        return switch (reservation.getResourceType()) {
            case STORAGE_BYTES -> Math.max(0L, actualStorageBytes);
            case BANDWIDTH_BYTES -> Math.max(0L, actualBandwidthBytes);
            case REQUEST_COUNT -> actualRequestCounts != null
                    ? Math.max(0L, actualRequestCounts.getOrDefault(reservation.getRequestClass(), reservation.getReservedAmount()))
                    : reservation.getReservedAmount();
        };
    }

    private void updateConnectionProtectionMode(StorageConnectionEntity connection, List<UsageBudgetEntity> budgets) {
        boolean anyUnknown = budgets.stream().anyMatch(b ->
                b.getVerificationStatus() == BudgetVerificationStatus.UNKNOWN
                        || b.getVerificationStatus() == BudgetVerificationStatus.UNVERIFIED
                        || b.getVerificationStatus() == BudgetVerificationStatus.STALE);
        boolean anyBlocked = budgets.stream().anyMatch(b ->
                b.getVerificationStatus() == BudgetVerificationStatus.BLOCKED || b.getRemainingSafeAllowance() <= 0L);
        boolean anyRestricted = budgets.stream().anyMatch(b -> b.getVerificationStatus() == BudgetVerificationStatus.RESTRICTED);
        boolean anyApproaching = budgets.stream().anyMatch(b -> {
            long usable = Math.max(1L, b.getVerifiedLimit() - b.getSafetyReserve());
            return b.getRemainingSafeAllowance() <= Math.max(1L, usable / 5L);
        });

        if (anyUnknown) {
            connection.setCostProtectionMode(CostProtectionMode.USAGE_UNKNOWN);
        } else if (anyBlocked) {
            connection.setCostProtectionMode(CostProtectionMode.BLOCKED);
        } else if (anyRestricted) {
            connection.setCostProtectionMode(CostProtectionMode.RESTRICTED);
        } else if (anyApproaching) {
            connection.setCostProtectionMode(CostProtectionMode.APPROACHING_LIMIT);
        } else {
            connection.setCostProtectionMode(CostProtectionMode.SAFE);
        }
        connectionRepository.save(connection);
    }

    private CostProtectionBlockedException blockAndAudit(CostReservationRequest request,
                                                         String reasonCode,
                                                         String message,
                                                         ResourceType resourceType,
                                                         RequestClass requestClass,
                                                         long requestedAmount,
                                                         long remainingSafeAllowance) {
        usageAuditService.recordEvent(
                request.userId(),
                request.storageConnectionId(),
                request.operationType(),
                resourceType,
                requestClass,
                requestedAmount,
                request.operationId(),
                UsageEventStatus.BLOCKED,
                reasonCode + ": " + message
        );
        return new CostProtectionBlockedException(
                reasonCode,
                message,
                request.storageConnectionId(),
                resourceType,
                requestClass,
                requestedAmount,
                remainingSafeAllowance
        );
    }

    private record RequiredDeduction(ResourceType resourceType, RequestClass requestClass, long amount) {}

    private record BudgetMatch(UsageBudgetEntity budget, RequiredDeduction deduction) {}
}
