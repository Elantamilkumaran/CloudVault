package com.cloudvault.cost;

import com.cloudvault.common.exception.CostProtectionBlockedException;
import com.cloudvault.common.exception.CostProtectionSystemException;
import com.cloudvault.domain.enums.OperationType;
import com.cloudvault.domain.enums.ProviderType;
import com.cloudvault.domain.enums.RequestClass;
import com.cloudvault.storage.provider.ProviderCredentials;
import com.cloudvault.storage.provider.ProviderRequestClassifier;
import com.cloudvault.storage.provider.StorageProvider;
import com.cloudvault.storage.provider.StorageProviderRegistry;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/**
 * Centralized execution gateway for all cloud storage provider operations.
 * Enforces default-deny cost protection before every provider SDK call and reconciles
 * actual storage, bandwidth, and request consumption afterward.
 */
@Component
public class GuardedStorageExecutor {

    private final CostProtectionService costProtectionService;
    private final StorageProviderRegistry providerRegistry;
    private final ProviderRequestClassifier requestClassifier;

    public GuardedStorageExecutor(CostProtectionService costProtectionService,
                                  StorageProviderRegistry providerRegistry,
                                  ProviderRequestClassifier requestClassifier) {
        this.costProtectionService = costProtectionService;
        this.providerRegistry = providerRegistry;
        this.requestClassifier = requestClassifier;
    }

    public <T> T execute(UUID userId,
                         UUID connectionId,
                         ProviderCredentials credentials,
                         OperationType operationType,
                         String idempotencyKey,
                         long proposedStorageBytes,
                         long proposedBandwidthBytes,
                         Map<RequestClass, Long> customRequestCounts,
                         GuardedOperation<T> callback) {
        String operationId = UUID.randomUUID().toString();
        Map<RequestClass, Long> requestCounts = (customRequestCounts != null && !customRequestCounts.isEmpty())
                ? customRequestCounts
                : Map.of(requestClassifier.classify(credentials.provider(), operationType), 1L);

        CostReservationRequest reservationRequest = new CostReservationRequest(
                userId,
                connectionId,
                operationId,
                idempotencyKey != null ? idempotencyKey : operationId,
                operationType,
                proposedStorageBytes,
                proposedBandwidthBytes,
                requestCounts
        );

        CostReservationTicket ticket = costProtectionService.authorizeAndReserve(reservationRequest);
        StorageProvider provider = providerRegistry.getProvider(credentials.provider());
        ExecutionOutcome outcome = new ExecutionOutcome(requestCounts);

        try {
            T result = callback.run(provider, ticket, outcome);
            costProtectionService.commitReservation(
                    operationId,
                    userId,
                    outcome.getActualStorageBytes(),
                    outcome.getActualBandwidthBytes(),
                    outcome.getActualRequestCounts()
            );
            return result;
        } catch (CostProtectionBlockedException ex) {
            costProtectionService.releaseReservation(
                    operationId,
                    userId,
                    ex.getMessage(),
                    outcome.getActualBandwidthBytes(),
                    outcome.getActualRequestCounts()
            );
            throw ex;
        } catch (RuntimeException ex) {
            costProtectionService.releaseReservation(
                    operationId,
                    userId,
                    ex.getClass().getSimpleName(),
                    outcome.getActualBandwidthBytes(),
                    outcome.getActualRequestCounts()
            );
            throw ex;
        } catch (Exception ex) {
            costProtectionService.releaseReservation(
                    operationId,
                    userId,
                    ex.getClass().getSimpleName(),
                    outcome.getActualBandwidthBytes(),
                    outcome.getActualRequestCounts()
            );
            throw new CostProtectionSystemException("Storage operation failed safely", ex);
        }
    }

    /**
     * Executes a single metered retry after authorizing an explicit RETRY_OPERATION request reservation.
     */
    public <T> T executeMeteredRetry(UUID userId,
                                     UUID connectionId,
                                     ProviderCredentials credentials,
                                     String idempotencyKey,
                                     GuardedOperation<T> callback) {
        RequestClass retryClass = requestClassifier.classify(credentials.provider(), OperationType.RETRY_OPERATION);
        return execute(
                userId,
                connectionId,
                credentials,
                OperationType.RETRY_OPERATION,
                idempotencyKey,
                0L,
                0L,
                Map.of(retryClass, 1L),
                callback
        );
    }

    public RequestClass classify(ProviderType provider, OperationType operationType) {
        return requestClassifier.classify(provider, operationType);
    }

    @FunctionalInterface
    public interface GuardedOperation<T> {
        T run(StorageProvider provider, CostReservationTicket ticket, ExecutionOutcome outcome) throws Exception;
    }

    public static final class ExecutionOutcome {
        private long actualStorageBytes;
        private long actualBandwidthBytes;
        private final Map<RequestClass, Long> actualRequestCounts;

        public ExecutionOutcome(Map<RequestClass, Long> initialReservedRequests) {
            this.actualRequestCounts = new EnumMap<>(RequestClass.class);
            if (initialReservedRequests != null) {
                this.actualRequestCounts.putAll(initialReservedRequests);
            }
        }

        public long getActualStorageBytes() { return actualStorageBytes; }
        public void setActualStorageBytes(long actualStorageBytes) { this.actualStorageBytes = Math.max(0L, actualStorageBytes); }
        public long getActualBandwidthBytes() { return actualBandwidthBytes; }
        public void setActualBandwidthBytes(long actualBandwidthBytes) { this.actualBandwidthBytes = Math.max(0L, actualBandwidthBytes); }
        public Map<RequestClass, Long> getActualRequestCounts() { return actualRequestCounts; }

        public void recordRequests(RequestClass requestClass, long count) {
            actualRequestCounts.put(requestClass, Math.max(0L, count));
        }
    }
}
