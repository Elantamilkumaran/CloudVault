package com.cloudvault.connection;

import com.cloudvault.common.exception.BadRequestException;
import com.cloudvault.common.exception.ResourceNotFoundException;
import com.cloudvault.connection.ConnectionDtos.AllowanceConfig;
import com.cloudvault.connection.ConnectionDtos.ConnectionResponse;
import com.cloudvault.connection.ConnectionDtos.ConnectionTestResponse;
import com.cloudvault.connection.ConnectionDtos.CreateConnectionRequest;
import com.cloudvault.connection.ConnectionDtos.RotateCredentialsRequest;
import com.cloudvault.cost.CostProtectionService;
import com.cloudvault.cost.GuardedStorageExecutor;
import com.cloudvault.domain.entity.FileEntity;
import com.cloudvault.domain.entity.StorageConnectionEntity;
import com.cloudvault.domain.entity.UsageBudgetEntity;
import com.cloudvault.domain.enums.BudgetVerificationStatus;
import com.cloudvault.domain.enums.ConnectionStatus;
import com.cloudvault.domain.enums.CostProtectionMode;
import com.cloudvault.domain.enums.OperationType;
import com.cloudvault.domain.enums.ProviderType;
import com.cloudvault.domain.enums.RequestClass;
import com.cloudvault.domain.enums.ResourceType;
import com.cloudvault.domain.repository.FileRepository;
import com.cloudvault.domain.repository.StorageConnectionRepository;
import com.cloudvault.domain.repository.UsageBudgetRepository;
import com.cloudvault.security.AesGcmEncryptionService;
import com.cloudvault.storage.provider.ProviderCredentials;
import com.cloudvault.storage.provider.StorageProviderModels.BucketInventoryResult;
import com.cloudvault.storage.provider.StorageProviderModels.ConnectionTestResult;
import com.cloudvault.storage.provider.StorageProviderModels.ObjectSummary;
import com.cloudvault.storage.provider.StorageProviderModels.ProviderUsageReport;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class StorageConnectionService {

    private final StorageConnectionRepository connectionRepository;
    private final UsageBudgetRepository budgetRepository;
    private final FileRepository fileRepository;
    private final AesGcmEncryptionService encryptionService;
    private final GuardedStorageExecutor guardedExecutor;
    private final CostProtectionService costProtectionService;
    private final ObjectMapper objectMapper;

    public StorageConnectionService(StorageConnectionRepository connectionRepository,
                                    UsageBudgetRepository budgetRepository,
                                    FileRepository fileRepository,
                                    AesGcmEncryptionService encryptionService,
                                    GuardedStorageExecutor guardedExecutor,
                                    CostProtectionService costProtectionService,
                                    ObjectMapper objectMapper) {
        this.connectionRepository = connectionRepository;
        this.budgetRepository = budgetRepository;
        this.fileRepository = fileRepository;
        this.encryptionService = encryptionService;
        this.guardedExecutor = guardedExecutor;
        this.costProtectionService = costProtectionService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public List<ConnectionResponse> listConnections(UUID userId) {
        return connectionRepository.findAllByUserIdOrderByCreatedAtDesc(userId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public StorageConnectionEntity requireOwnedConnection(UUID userId, UUID connectionId) {
        return connectionRepository.findByIdAndUserId(connectionId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Storage connection not found."));
    }

    public ProviderCredentials decryptCredentials(StorageConnectionEntity connection) {
        try {
            String json = encryptionService.decrypt(connection.getEncryptedCredentials());
            CredentialPayload payload = objectMapper.readValue(json, CredentialPayload.class);
            return new ProviderCredentials(
                    connection.getProvider(),
                    connection.getBucketName(),
                    connection.getEndpoint(),
                    connection.getRegion(),
                    payload.accessKeyId(),
                    payload.secretAccessKey()
            );
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to read stored provider credentials.");
        }
    }

    @Transactional
    public ConnectionResponse createConnection(UUID userId, CreateConnectionRequest request) {
        validateEndpoint(request.endpoint());
        if (connectionRepository.existsByUserIdAndConnectionNameIgnoreCase(userId, request.connectionName().trim())) {
            throw new BadRequestException("A storage connection with this name already exists.");
        }

        StorageConnectionEntity entity = new StorageConnectionEntity();
        entity.setUserId(userId);
        entity.setProvider(request.provider());
        entity.setConnectionName(request.connectionName().trim());
        entity.setBucketName(request.bucketName().trim());
        entity.setEndpoint(request.endpoint().trim());
        entity.setRegion(request.region().trim());
        entity.setEncryptedCredentials(encryptPair(request.accessKeyId().trim(), request.secretAccessKey().trim()));
        entity.setConnectionStatus(ConnectionStatus.PENDING_VERIFICATION);
        entity.setCostProtectionMode(CostProtectionMode.RESTRICTED);
        entity.setDedicatedBucketConfirmed(request.dedicatedBucketConfirmed());
        connectionRepository.save(entity);

        initializeBudgets(entity, request.initialAllowances());
        return toResponse(entity);
    }

    public ConnectionTestResponse testAndInventoryConnection(UUID userId, UUID connectionId) {
        StorageConnectionEntity entity = requireOwnedConnection(userId, connectionId);
        ProviderCredentials credentials = decryptCredentials(entity);

        ConnectionTestResult testResult = guardedExecutor.execute(
                userId,
                connectionId,
                credentials,
                OperationType.TEST_CONNECTION,
                "test-" + UUID.randomUUID(),
                0L,
                0L,
                null,
                (provider, ticket, outcome) -> provider.testConnection(credentials)
        );

        if (!testResult.reachable()) {
            entity = requireOwnedConnection(userId, connectionId);
            entity.setConnectionStatus(ConnectionStatus.ERROR);
            entity.setCostProtectionMode(CostProtectionMode.BLOCKED);
            connectionRepository.save(entity);
            return new ConnectionTestResponse(connectionId, false, testResult.message(), 0L, 0L, CostProtectionMode.BLOCKED);
        }

        BucketInventoryResult inventory = guardedExecutor.execute(
                userId,
                connectionId,
                credentials,
                OperationType.INVENTORY_BUCKET,
                "inv-" + UUID.randomUUID(),
                0L,
                0L,
                null,
                (provider, ticket, outcome) -> {
                    BucketInventoryResult inv = provider.inventoryBucket(credentials);
                    RequestClass listClass = guardedExecutor.classify(credentials.provider(), OperationType.INVENTORY_BUCKET);
                    outcome.recordRequests(listClass, Math.max(1, inv.listRequestsExecuted()));
                    return inv;
                }
        );

        entity = requireOwnedConnection(userId, connectionId);
        syncInventoriedObjects(entity, inventory.objects());
        entity.setConnectionStatus(ConnectionStatus.CONNECTED);
        entity.setLastInventoryAt(Instant.now());
        connectionRepository.save(entity);

        ProviderUsageReport report = guardedExecutor.execute(
                userId,
                connectionId,
                credentials,
                OperationType.RECONCILE_USAGE,
                "rec-" + UUID.randomUUID(),
                0L,
                0L,
                null,
                (provider, ticket, outcome) -> provider.fetchProviderUsage(credentials)
        );

        Long providerStorage = report.supported() ? report.reportedStorageBytes() : inventory.totalBytes();
        Long providerBw = report.supported() ? report.reportedBandwidthBytes() : null;
        costProtectionService.reconcileUsage(
                userId,
                connectionId,
                inventory.totalBytes(),
                providerStorage,
                providerBw,
                true,
                "Initial bucket inventory verified " + inventory.objectCount() + " objects (" + inventory.totalBytes() + " bytes)."
        );

        StorageConnectionEntity refreshed = requireOwnedConnection(userId, connectionId);
        return new ConnectionTestResponse(
                connectionId,
                true,
                testResult.message(),
                inventory.objectCount(),
                inventory.totalBytes(),
                refreshed.getCostProtectionMode()
        );
    }

    @Transactional
    public void rotateCredentials(UUID userId, UUID connectionId, RotateCredentialsRequest request) {
        StorageConnectionEntity entity = requireOwnedConnection(userId, connectionId);
        entity.setEncryptedCredentials(encryptPair(request.accessKeyId().trim(), request.secretAccessKey().trim()));
        entity.setConnectionStatus(ConnectionStatus.PENDING_VERIFICATION);
        entity.setCostProtectionMode(CostProtectionMode.RESTRICTED);
        connectionRepository.save(entity);
    }

    @Transactional
    public void disconnectConnection(UUID userId, UUID connectionId) {
        StorageConnectionEntity entity = requireOwnedConnection(userId, connectionId);
        entity.setConnectionStatus(ConnectionStatus.DISCONNECTED);
        entity.setCostProtectionMode(CostProtectionMode.BLOCKED);
        connectionRepository.save(entity);
        connectionRepository.delete(entity);
    }

    private void initializeBudgets(StorageConnectionEntity connection, AllowanceConfig cfg) {
        Instant now = Instant.now();
        boolean hasConfig = cfg != null;
        BudgetVerificationStatus initialStatus = hasConfig
                ? BudgetVerificationStatus.VERIFIED
                : BudgetVerificationStatus.UNVERIFIED;

        String source = hasConfig && cfg.allowanceSource() != null && !cfg.allowanceSource().isBlank()
                ? cfg.allowanceSource().trim()
                : "UNCONFIGURED";
        String notes = hasConfig && cfg.verificationNotes() != null
                ? cfg.verificationNotes().trim()
                : "Run connection test & bucket inventory before enabling writes.";

        // Storage budget
        createBudgetRow(
                connection,
                ResourceType.STORAGE_BYTES,
                RequestClass.STORAGE_TOTAL,
                hasConfig ? cfg.freeStorageBytes() : 0L,
                hasConfig ? enforceMinimumReserve(cfg.storageSafetyReserveBytes(), cfg.freeStorageBytes()) : 0L,
                initialStatus,
                source,
                notes,
                now
        );

        // Bandwidth / egress budget
        createBudgetRow(
                connection,
                ResourceType.BANDWIDTH_BYTES,
                RequestClass.BANDWIDTH_EGRESS,
                hasConfig ? cfg.freeBandwidthBytes() : 0L,
                hasConfig ? enforceMinimumReserve(cfg.bandwidthSafetyReserveBytes(), cfg.freeBandwidthBytes()) : 0L,
                initialStatus,
                source,
                notes,
                now
        );

        if (connection.getProvider() == ProviderType.BACKBLAZE_B2) {
            createBudgetRow(connection, ResourceType.REQUEST_COUNT, RequestClass.B2_CLASS_A,
                    hasConfig ? cfg.freeDeleteRequests() : 0L,
                    hasConfig ? enforceMinimumReserve(cfg.deleteRequestsSafetyReserve(), cfg.freeDeleteRequests()) : 0L,
                    initialStatus, source, notes, now);
            createBudgetRow(connection, ResourceType.REQUEST_COUNT, RequestClass.B2_CLASS_B,
                    hasConfig ? cfg.freeReadRequests() : 0L,
                    hasConfig ? enforceMinimumReserve(cfg.readRequestsSafetyReserve(), cfg.freeReadRequests()) : 0L,
                    initialStatus, source, notes, now);
            createBudgetRow(connection, ResourceType.REQUEST_COUNT, RequestClass.B2_CLASS_C,
                    hasConfig ? cfg.freeWriteListRequests() : 0L,
                    hasConfig ? enforceMinimumReserve(cfg.writeListRequestsSafetyReserve(), cfg.freeWriteListRequests()) : 0L,
                    initialStatus, source, notes, now);
        } else {
            createBudgetRow(connection, ResourceType.REQUEST_COUNT, RequestClass.TIGRIS_CLASS_A,
                    hasConfig ? cfg.freeWriteListRequests() : 0L,
                    hasConfig ? enforceMinimumReserve(cfg.writeListRequestsSafetyReserve(), cfg.freeWriteListRequests()) : 0L,
                    initialStatus, source, notes, now);
            createBudgetRow(connection, ResourceType.REQUEST_COUNT, RequestClass.TIGRIS_CLASS_B,
                    hasConfig ? cfg.freeReadRequests() : 0L,
                    hasConfig ? enforceMinimumReserve(cfg.readRequestsSafetyReserve(), cfg.freeReadRequests()) : 0L,
                    initialStatus, source, notes, now);
            createBudgetRow(connection, ResourceType.REQUEST_COUNT, RequestClass.TIGRIS_DELETE_OP,
                    hasConfig ? cfg.freeDeleteRequests() : 0L,
                    hasConfig ? enforceMinimumReserve(cfg.deleteRequestsSafetyReserve(), cfg.freeDeleteRequests()) : 0L,
                    initialStatus, source, notes, now);
        }

        if (hasConfig) {
            connection.setCostProtectionMode(CostProtectionMode.RESTRICTED);
            connectionRepository.save(connection);
        }
    }

    private long enforceMinimumReserve(long requestedReserve, long limit) {
        if (limit <= 0) {
            return 0L;
        }
        long minReserve = Math.max(1L, limit / 10L);
        return Math.max(minReserve, Math.min(requestedReserve, limit));
    }

    private void createBudgetRow(StorageConnectionEntity conn,
                                 ResourceType resourceType,
                                 RequestClass requestClass,
                                 long verifiedLimit,
                                 long safetyReserve,
                                 BudgetVerificationStatus status,
                                 String source,
                                 String notes,
                                 Instant now) {
        UsageBudgetEntity b = new UsageBudgetEntity();
        b.setUserId(conn.getUserId());
        b.setStorageConnectionId(conn.getId());
        b.setResourceType(resourceType);
        b.setRequestClass(requestClass);
        b.setVerifiedLimit(verifiedLimit);
        b.setRecordedUsage(0L);
        b.setReservedUsage(0L);
        b.setSafetyReserve(safetyReserve);
        b.setVerificationStatus(status);
        b.setAllowanceSource(source);
        b.setVerificationNotes(notes);
        b.setEffectiveDate(now);
        b.setLastVerifiedAt(status == BudgetVerificationStatus.VERIFIED ? now : null);
        b.recalculateRemainingSafeAllowance();
        budgetRepository.save(b);
    }

    private void syncInventoriedObjects(StorageConnectionEntity connection, List<ObjectSummary> objects) {
        for (ObjectSummary obj : objects) {
            if (obj.objectKey().endsWith("/")) {
                continue;
            }
            fileRepository.findByStorageConnectionIdAndObjectKey(connection.getId(), obj.objectKey())
                    .orElseGet(() -> {
                        FileEntity file = new FileEntity();
                        file.setUserId(connection.getUserId());
                        file.setStorageConnectionId(connection.getId());
                        file.setObjectKey(obj.objectKey());
                        int idx = obj.objectKey().lastIndexOf('/');
                        file.setFileName(idx >= 0 ? obj.objectKey().substring(idx + 1) : obj.objectKey());
                        file.setContentType("application/octet-stream");
                        file.setFileSize(obj.sizeBytes());
                        file.setChecksum(obj.eTag());
                        file.setLastModified(obj.lastModified() != null ? obj.lastModified() : Instant.now());
                        return fileRepository.save(file);
                    });
        }
    }

    private String encryptPair(String accessKeyId, String secretAccessKey) {
        try {
            String json = objectMapper.writeValueAsString(new CredentialPayload(accessKeyId, secretAccessKey));
            return encryptionService.encrypt(json);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to encrypt provider credentials", ex);
        }
    }

    private void validateEndpoint(String endpoint) {
        try {
            URI uri = URI.create(endpoint.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())) {
                throw new BadRequestException("Endpoint must use https:// or http://");
            }
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                throw new BadRequestException("Endpoint host is required.");
            }
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Invalid endpoint URL.");
        }
    }

    public ConnectionResponse toResponse(StorageConnectionEntity e) {
        return new ConnectionResponse(
                e.getId(),
                e.getProvider(),
                e.getConnectionName(),
                e.getBucketName(),
                e.getEndpoint(),
                e.getRegion(),
                e.getConnectionStatus(),
                e.getCostProtectionMode(),
                e.isDedicatedBucketConfirmed(),
                e.getLastInventoryAt(),
                e.getLastReconciledAt(),
                e.getCreatedAt()
        );
    }

    private record CredentialPayload(String accessKeyId, String secretAccessKey) {}
}
