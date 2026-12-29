package com.cloudvault.cost;

import com.cloudvault.domain.entity.UsageEventEntity;
import com.cloudvault.domain.enums.BudgetVerificationStatus;
import com.cloudvault.domain.enums.CostProtectionMode;
import com.cloudvault.domain.enums.OperationType;
import com.cloudvault.domain.enums.RequestClass;
import com.cloudvault.domain.enums.ResourceType;
import com.cloudvault.domain.enums.UsageEventStatus;
import com.cloudvault.domain.repository.StorageConnectionRepository;
import com.cloudvault.domain.repository.UsageBudgetRepository;
import com.cloudvault.domain.repository.UsageEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Records usage, stale transitions, and block audit events in an independent transaction so
 * blocked attempts and stale flags persist even when the caller's reservation transaction rolls back.
 */
@Service
public class UsageAuditService {

    private static final Logger log = LoggerFactory.getLogger(UsageAuditService.class);
    private final UsageEventRepository usageEventRepository;
    private final UsageBudgetRepository usageBudgetRepository;
    private final StorageConnectionRepository connectionRepository;

    public UsageAuditService(UsageEventRepository usageEventRepository,
                             UsageBudgetRepository usageBudgetRepository,
                             StorageConnectionRepository connectionRepository) {
        this.usageEventRepository = usageEventRepository;
        this.usageBudgetRepository = usageBudgetRepository;
        this.connectionRepository = connectionRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordEvent(UUID userId,
                            UUID connectionId,
                            OperationType operationType,
                            ResourceType resourceType,
                            RequestClass requestClass,
                            long quantity,
                            String operationId,
                            UsageEventStatus status,
                            String blockReason) {
        try {
            UsageEventEntity event = new UsageEventEntity();
            event.setUserId(userId);
            event.setStorageConnectionId(connectionId);
            event.setOperationType(operationType);
            event.setResourceType(resourceType);
            event.setRequestClass(requestClass);
            event.setQuantity(Math.max(0L, quantity));
            event.setOperationId(operationId);
            event.setStatus(status);
            event.setBlockReason(blockReason);
            event.setTimestamp(Instant.now());
            usageEventRepository.save(event);
        } catch (Exception ex) {
            log.warn("Unable to persist usage audit event for operationId={}: {}", operationId, ex.getClass().getSimpleName());
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markBudgetStale(UUID budgetId, UUID connectionId) {
        try {
            usageBudgetRepository.findById(budgetId).ifPresent(b -> {
                b.setVerificationStatus(BudgetVerificationStatus.STALE);
                b.recalculateRemainingSafeAllowance();
                usageBudgetRepository.save(b);
            });
            connectionRepository.findById(connectionId).ifPresent(c -> {
                c.setCostProtectionMode(CostProtectionMode.USAGE_UNKNOWN);
                connectionRepository.save(c);
            });
        } catch (Exception ex) {
            log.warn("Unable to persist STALE budget status for budgetId={}: {}", budgetId, ex.getClass().getSimpleName());
        }
    }
}
