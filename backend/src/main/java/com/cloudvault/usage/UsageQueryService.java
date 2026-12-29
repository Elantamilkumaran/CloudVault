package com.cloudvault.usage;

import com.cloudvault.config.CloudVaultProperties;
import com.cloudvault.domain.entity.StorageConnectionEntity;
import com.cloudvault.domain.entity.UsageBudgetEntity;
import com.cloudvault.domain.entity.UsageEventEntity;
import com.cloudvault.domain.enums.BudgetVerificationStatus;
import com.cloudvault.domain.enums.CostProtectionMode;
import com.cloudvault.domain.enums.ProviderType;
import com.cloudvault.domain.enums.RequestClass;
import com.cloudvault.domain.enums.ResourceType;
import com.cloudvault.domain.enums.UsageEventStatus;
import com.cloudvault.domain.repository.StorageConnectionRepository;
import com.cloudvault.domain.repository.UsageBudgetRepository;
import com.cloudvault.domain.repository.UsageEventRepository;
import com.cloudvault.common.exception.ResourceNotFoundException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class UsageQueryService {

    private final StorageConnectionRepository connectionRepository;
    private final UsageBudgetRepository budgetRepository;
    private final UsageEventRepository eventRepository;
    private final CloudVaultProperties properties;

    public UsageQueryService(StorageConnectionRepository connectionRepository,
                             UsageBudgetRepository budgetRepository,
                             UsageEventRepository eventRepository,
                             CloudVaultProperties properties) {
        this.connectionRepository = connectionRepository;
        this.budgetRepository = budgetRepository;
        this.eventRepository = eventRepository;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public List<ConnectionUsageSummary> getAllUsage(UUID userId) {
        return connectionRepository.findAllByUserIdOrderByCreatedAtDesc(userId)
                .stream()
                .map(conn -> buildSummary(userId, conn))
                .toList();
    }

    @Transactional(readOnly = true)
    public ConnectionUsageSummary getConnectionUsage(UUID userId, UUID connectionId) {
        StorageConnectionEntity conn = connectionRepository.findByIdAndUserId(connectionId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Storage connection not found."));
        return buildSummary(userId, conn);
    }

    @Transactional(readOnly = true)
    public List<UsageBudgetDto> getAllBudgets(UUID userId) {
        return budgetRepository.findAllByUserIdOrderByStorageConnectionIdAscResourceTypeAscRequestClassAsc(userId)
                .stream()
                .map(this::toBudgetDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<UsageEventDto> getEvents(UUID userId, UUID connectionId, int limit) {
        int clamped = Math.min(Math.max(1, limit), 200);
        List<UsageEventEntity> events = connectionId != null
                ? eventRepository.findAllByUserIdAndStorageConnectionIdOrderByTimestampDesc(userId, connectionId, PageRequest.of(0, clamped))
                : eventRepository.findAllByUserIdOrderByTimestampDesc(userId, PageRequest.of(0, clamped));
        return events.stream().map(this::toEventDto).toList();
    }

    @Transactional(readOnly = true)
    public CostProtectionStatusDto getGlobalStatus(UUID userId) {
        var cfg = properties.costProtection();
        List<ConnectionUsageSummary> connections = getAllUsage(userId);
        List<UsageEventDto> recentBlocked = getEvents(userId, null, 100).stream()
                .filter(e -> e.status() == UsageEventStatus.BLOCKED)
                .toList();
        return new CostProtectionStatusDto(
                cfg.enabled(),
                cfg.zeroOverageMode(),
                cfg.unknownUsagePolicy(),
                cfg.budgetExceededPolicy(),
                cfg.staleThresholdSeconds(),
                connections,
                recentBlocked
        );
    }

    private ConnectionUsageSummary buildSummary(UUID userId, StorageConnectionEntity conn) {
        List<UsageBudgetDto> budgets = budgetRepository
                .findAllByUserIdAndStorageConnectionIdOrderByResourceTypeAscRequestClassAsc(userId, conn.getId())
                .stream()
                .map(this::toBudgetDto)
                .toList();
        return new ConnectionUsageSummary(
                conn.getId(),
                conn.getConnectionName(),
                conn.getProvider(),
                conn.getBucketName(),
                conn.getConnectionStatus().name(),
                conn.getCostProtectionMode(),
                conn.isDedicatedBucketConfirmed(),
                conn.getLastInventoryAt(),
                conn.getLastReconciledAt(),
                budgets
        );
    }

    private UsageBudgetDto toBudgetDto(UsageBudgetEntity b) {
        return new UsageBudgetDto(
                b.getId(),
                b.getStorageConnectionId(),
                b.getResourceType(),
                b.getRequestClass(),
                b.getVerifiedLimit(),
                b.getRecordedUsage(),
                b.getProviderReportedUsage(),
                b.getReservedUsage(),
                b.getSafetyReserve(),
                b.getRemainingSafeAllowance(),
                b.getVerificationStatus(),
                b.getAllowanceSource(),
                b.getVerificationNotes(),
                b.getLastVerifiedAt()
        );
    }

    private UsageEventDto toEventDto(UsageEventEntity e) {
        return new UsageEventDto(
                e.getId(),
                e.getStorageConnectionId(),
                e.getOperationType().name(),
                e.getResourceType(),
                e.getRequestClass(),
                e.getQuantity(),
                e.getOperationId(),
                e.getStatus(),
                e.getBlockReason(),
                e.getTimestamp()
        );
    }

    public record UsageBudgetDto(
            UUID id,
            UUID storageConnectionId,
            ResourceType resourceType,
            RequestClass requestClass,
            long verifiedLimit,
            long recordedUsage,
            Long providerReportedUsage,
            long reservedUsage,
            long safetyReserve,
            long remainingSafeAllowance,
            BudgetVerificationStatus verificationStatus,
            String allowanceSource,
            String verificationNotes,
            Instant lastVerifiedAt
    ) {}

    public record UsageEventDto(
            UUID id,
            UUID storageConnectionId,
            String operationType,
            ResourceType resourceType,
            RequestClass requestClass,
            long quantity,
            String operationId,
            UsageEventStatus status,
            String blockReason,
            Instant timestamp
    ) {}

    public record ConnectionUsageSummary(
            UUID connectionId,
            String connectionName,
            ProviderType provider,
            String bucketName,
            String connectionStatus,
            CostProtectionMode costProtectionMode,
            boolean dedicatedBucketConfirmed,
            Instant lastInventoryAt,
            Instant lastReconciledAt,
            List<UsageBudgetDto> budgets
    ) {}

    public record CostProtectionStatusDto(
            boolean costProtectionEnabled,
            boolean zeroOverageMode,
            String unknownUsagePolicy,
            String budgetExceededPolicy,
            long staleThresholdSeconds,
            List<ConnectionUsageSummary> connections,
            List<UsageEventDto> recentBlockedEvents
    ) {}
}
