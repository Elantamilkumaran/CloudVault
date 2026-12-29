package com.cloudvault.cost;

import com.cloudvault.common.exception.CostProtectionBlockedException;
import com.cloudvault.common.exception.CostProtectionSystemException;
import com.cloudvault.config.CloudVaultProperties;
import com.cloudvault.connection.ConnectionDtos.AllowanceConfig;
import com.cloudvault.connection.ConnectionDtos.CreateConnectionRequest;
import com.cloudvault.connection.StorageConnectionService;
import com.cloudvault.domain.entity.UsageBudgetEntity;
import com.cloudvault.domain.entity.UserEntity;
import com.cloudvault.domain.enums.BudgetVerificationStatus;
import com.cloudvault.domain.enums.OperationType;
import com.cloudvault.domain.enums.ProviderType;
import com.cloudvault.domain.enums.RequestClass;
import com.cloudvault.domain.enums.ResourceType;
import com.cloudvault.domain.enums.UsageEventStatus;
import com.cloudvault.domain.repository.UsageBudgetRepository;
import com.cloudvault.domain.repository.UsageEventRepository;
import com.cloudvault.domain.repository.UserRepository;
import com.cloudvault.entitlement.EntitlementVerificationService;
import com.cloudvault.storage.provider.BackblazeB2StorageProvider;
import com.cloudvault.storage.provider.ProviderCredentials;
import com.cloudvault.storage.provider.StorageProviderModels.UploadObjectResult;
import com.cloudvault.storage.provider.TigrisStorageProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class CostProtectionIntegrationTest {

    private static final long MB = 1024L * 1024L;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private StorageConnectionService connectionService;

    @Autowired
    private CostProtectionService costProtectionService;

    @Autowired
    private GuardedStorageExecutor guardedExecutor;

    @Autowired
    private UsageBudgetRepository budgetRepository;

    @Autowired
    private UsageEventRepository eventRepository;

    @Autowired
    private EntitlementVerificationService entitlementService;

    @MockitoBean
    private BackblazeB2StorageProvider b2Provider;

    @MockitoBean
    private TigrisStorageProvider tigrisProvider;

    private UUID userId;
    private UUID b2ConnectionId;
    private ProviderCredentials b2Credentials;

    @BeforeEach
    void setUp() {
        when(b2Provider.getProviderType()).thenReturn(ProviderType.BACKBLAZE_B2);
        when(tigrisProvider.getProviderType()).thenReturn(ProviderType.TIGRIS);

        UserEntity user = new UserEntity();
        user.setName("Cost Guard Tester");
        user.setEmail("tester-" + UUID.randomUUID() + "@cloudvault.local");
        user.setPasswordHash("hashed");
        user.setRole("USER");
        userRepository.save(user);
        this.userId = user.getId();

        // Safe storage = 600 MB limit - 100 MB safety reserve = 500 MB safe allowance
        var allowances = new AllowanceConfig(
                600 * MB, 100 * MB,
                1000 * MB, 100 * MB,
                1000L, 100L,
                500L, 50L,
                500L, 50L,
                "TEST_VERIFIED_FREE_TIER",
                "Test verified free tier"
        );
        var connResp = connectionService.createConnection(userId, new CreateConnectionRequest(
                ProviderType.BACKBLAZE_B2,
                "B2-Test-" + UUID.randomUUID(),
                "c1test",
                "https://s3.us-east-005.backblazeb2.com",
                "us-east-005",
                "testKeyId",
                "testSecretKey",
                true,
                allowances
        ));
        this.b2ConnectionId = connResp.id();
        this.b2Credentials = connectionService.decryptCredentials(
                connectionService.requireOwnedConnection(userId, b2ConnectionId)
        );
    }

    @Test
    void uploadBlockedWhenStorageAllowanceInsufficient() {
        assertThatThrownBy(() -> guardedExecutor.execute(
                userId,
                b2ConnectionId,
                b2Credentials,
                OperationType.UPLOAD_OBJECT,
                "idem-" + UUID.randomUUID(),
                501 * MB,
                0L,
                Map.of(RequestClass.B2_CLASS_C, 1L),
                (provider, ticket, outcome) -> provider.putObject(b2Credentials, "big.bin", new ByteArrayInputStream(new byte[10]), 10, "application/octet-stream")
        )).isInstanceOf(CostProtectionBlockedException.class)
                .hasMessageContaining("524288000");

        verify(b2Provider, never()).putObject(any(), anyString(), any(), anyLong(), anyString());

        var blockedEvents = eventRepository.findAllByUserIdAndStorageConnectionIdOrderByTimestampDesc(
                userId, b2ConnectionId, PageRequest.of(0, 10));
        assertThat(blockedEvents).anyMatch(e -> e.getStatus() == UsageEventStatus.BLOCKED);
    }

    @Test
    void uploadAllowedWhenVerifiedSafeAllowanceSufficient() {
        when(b2Provider.putObject(any(), anyString(), any(), anyLong(), anyString()))
                .thenReturn(new UploadObjectResult("hello.txt", "etag-1", 100 * MB));

        UploadObjectResult res = guardedExecutor.execute(
                userId,
                b2ConnectionId,
                b2Credentials,
                OperationType.UPLOAD_OBJECT,
                "idem-" + UUID.randomUUID(),
                100 * MB,
                0L,
                Map.of(RequestClass.B2_CLASS_C, 1L),
                (provider, ticket, outcome) -> {
                    UploadObjectResult uploaded = provider.putObject(b2Credentials, "hello.txt", new ByteArrayInputStream(new byte[5]), 5, "text/plain");
                    outcome.setActualStorageBytes(100 * MB);
                    return uploaded;
                }
        );

        assertThat(res.objectKey()).isEqualTo("hello.txt");
        UsageBudgetEntity storageBudget = budgetRepository
                .findByStorageConnectionIdAndResourceTypeAndRequestClass(b2ConnectionId, ResourceType.STORAGE_BYTES, RequestClass.STORAGE_TOTAL)
                .orElseThrow();
        assertThat(storageBudget.getRecordedUsage()).isEqualTo(100 * MB);
        assertThat(storageBudget.getReservedUsage()).isZero();
        assertThat(storageBudget.getRemainingSafeAllowance()).isEqualTo(400 * MB);
    }

    @Test
    void uploadBlockedWhenUsageIsUnknown() {
        UsageBudgetEntity storageBudget = budgetRepository
                .findByStorageConnectionIdAndResourceTypeAndRequestClass(b2ConnectionId, ResourceType.STORAGE_BYTES, RequestClass.STORAGE_TOTAL)
                .orElseThrow();
        storageBudget.setVerificationStatus(BudgetVerificationStatus.UNKNOWN);
        budgetRepository.save(storageBudget);

        assertThatThrownBy(() -> guardedExecutor.execute(
                userId, b2ConnectionId, b2Credentials,
                OperationType.UPLOAD_OBJECT, "idem-" + UUID.randomUUID(),
                1024L, 0L, Map.of(RequestClass.B2_CLASS_C, 1L),
                (provider, ticket, outcome) -> null
        )).isInstanceOf(CostProtectionBlockedException.class)
                .hasMessageContaining("UNKNOWN");

        verify(b2Provider, never()).putObject(any(), anyString(), any(), anyLong(), anyString());
    }

    @Test
    void uploadBlockedWhenProviderUsageIsStale() {
        UsageBudgetEntity storageBudget = budgetRepository
                .findByStorageConnectionIdAndResourceTypeAndRequestClass(b2ConnectionId, ResourceType.STORAGE_BYTES, RequestClass.STORAGE_TOTAL)
                .orElseThrow();
        storageBudget.setLastVerifiedAt(Instant.now().minusSeconds(7200));
        budgetRepository.save(storageBudget);

        assertThatThrownBy(() -> guardedExecutor.execute(
                userId, b2ConnectionId, b2Credentials,
                OperationType.UPLOAD_OBJECT, "idem-" + UUID.randomUUID(),
                1024L, 0L, Map.of(RequestClass.B2_CLASS_C, 1L),
                (provider, ticket, outcome) -> null
        )).isInstanceOf(CostProtectionBlockedException.class)
                .hasMessageContaining("stale");

        UsageBudgetEntity updated = budgetRepository.findById(storageBudget.getId()).orElseThrow();
        assertThat(updated.getVerificationStatus()).isEqualTo(BudgetVerificationStatus.STALE);
    }

    @Test
    void uploadBlockedWhenRequestBudgetExhausted() {
        UsageBudgetEntity classCBudget = budgetRepository
                .findByStorageConnectionIdAndResourceTypeAndRequestClass(b2ConnectionId, ResourceType.REQUEST_COUNT, RequestClass.B2_CLASS_C)
                .orElseThrow();
        classCBudget.setRecordedUsage(450L); // 500 limit - 50 reserve = 450 safe
        classCBudget.recalculateRemainingSafeAllowance();
        budgetRepository.save(classCBudget);

        assertThatThrownBy(() -> guardedExecutor.execute(
                userId, b2ConnectionId, b2Credentials,
                OperationType.UPLOAD_OBJECT, "idem-" + UUID.randomUUID(),
                1024L, 0L, Map.of(RequestClass.B2_CLASS_C, 1L),
                (provider, ticket, outcome) -> null
        )).isInstanceOf(CostProtectionBlockedException.class)
                .hasMessageContaining("B2_CLASS_C");
    }

    @Test
    void downloadBlockedWhenBandwidthAllowanceInsufficient() {
        assertThatThrownBy(() -> guardedExecutor.execute(
                userId, b2ConnectionId, b2Credentials,
                OperationType.DOWNLOAD_OBJECT, "idem-" + UUID.randomUUID(),
                0L, 950 * MB, // safe bandwidth is 900 MB (1000 - 100 reserve)
                Map.of(RequestClass.B2_CLASS_B, 1L),
                (provider, ticket, outcome) -> provider.getObjectStream(b2Credentials, "movie.mp4", null, null)
        )).isInstanceOf(CostProtectionBlockedException.class)
                .hasMessageContaining("BANDWIDTH_BYTES");

        verify(b2Provider, never()).getObjectStream(any(), anyString(), any(), any());
    }

    @Test
    void multipartUploadMetersEveryRequestClassAndStorageBytes() {
        when(b2Provider.initiateMultipartUpload(any(), anyString(), anyString())).thenReturn("up-1");

        // Safe Class C is 450; requesting 451 multipart parts must block before initiating!
        assertThatThrownBy(() -> guardedExecutor.execute(
                userId, b2ConnectionId, b2Credentials,
                OperationType.MULTIPART_UPLOAD_PART, "idem-" + UUID.randomUUID(),
                10 * MB, 0L,
                Map.of(RequestClass.B2_CLASS_C, 451L),
                (provider, ticket, outcome) -> provider.initiateMultipartUpload(b2Credentials, "archive.zip", "application/zip")
        )).isInstanceOf(CostProtectionBlockedException.class);

        verify(b2Provider, never()).initiateMultipartUpload(any(), anyString(), anyString());

        // Valid 5-part multipart request reserves 10 MB storage + 7 Class C requests (init + 5 parts + complete)
        String uploadId = guardedExecutor.execute(
                userId, b2ConnectionId, b2Credentials,
                OperationType.MULTIPART_COMPLETE, "idem-" + UUID.randomUUID(),
                10 * MB, 0L,
                Map.of(RequestClass.B2_CLASS_C, 7L),
                (provider, ticket, outcome) -> {
                    outcome.setActualStorageBytes(10 * MB);
                    return provider.initiateMultipartUpload(b2Credentials, "archive.zip", "application/zip");
                }
        );
        assertThat(uploadId).isEqualTo("up-1");
        UsageBudgetEntity classCBudget = budgetRepository
                .findByStorageConnectionIdAndResourceTypeAndRequestClass(b2ConnectionId, ResourceType.REQUEST_COUNT, RequestClass.B2_CLASS_C)
                .orElseThrow();
        assertThat(classCBudget.getRecordedUsage()).isEqualTo(7L);
    }

    @Test
    void concurrentUploadsCannotExceedBudget() throws Exception {
        // Safe storage = 500 MB. Two simultaneous 400 MB uploads must NEVER both pass.
        when(b2Provider.putObject(any(), anyString(), any(), anyLong(), anyString()))
                .thenReturn(new UploadObjectResult("concurrent.bin", "etag", 400 * MB));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger(0);
        AtomicInteger blocked = new AtomicInteger(0);

        Callable<Void> task = () -> {
            ready.countDown();
            start.await();
            try {
                guardedExecutor.execute(
                        userId, b2ConnectionId, b2Credentials,
                        OperationType.UPLOAD_OBJECT, "concurrent-" + UUID.randomUUID(),
                        400 * MB, 0L, Map.of(RequestClass.B2_CLASS_C, 1L),
                        (provider, ticket, outcome) -> {
                            outcome.setActualStorageBytes(400 * MB);
                            return provider.putObject(b2Credentials, "file.bin", new ByteArrayInputStream(new byte[1]), 1, "application/octet-stream");
                        }
                );
                succeeded.incrementAndGet();
            } catch (CostProtectionBlockedException ex) {
                blocked.incrementAndGet();
            }
            return null;
        };

        List<Future<Void>> futures = List.of(pool.submit(task), pool.submit(task));
        ready.await();
        start.countDown();
        for (Future<Void> f : futures) f.get();
        pool.shutdown();

        assertThat(succeeded.get()).isEqualTo(1);
        assertThat(blocked.get()).isEqualTo(1);

        UsageBudgetEntity storageBudget = budgetRepository
                .findByStorageConnectionIdAndResourceTypeAndRequestClass(b2ConnectionId, ResourceType.STORAGE_BYTES, RequestClass.STORAGE_TOTAL)
                .orElseThrow();
        assertThat(storageBudget.getRecordedUsage() + storageBudget.getReservedUsage()).isEqualTo(400 * MB);
    }

    @Test
    void repeatedIdempotencyKeyCannotBypassReservations() {
        String key = "fixed-idem-key-" + UUID.randomUUID();
        costProtectionService.authorizeAndReserve(CostReservationRequest.forSingleRequest(
                userId, b2ConnectionId, "op-1-" + UUID.randomUUID(), key,
                OperationType.UPLOAD_OBJECT, RequestClass.B2_CLASS_C, 10 * MB, 0L
        ));

        assertThatThrownBy(() -> costProtectionService.authorizeAndReserve(CostReservationRequest.forSingleRequest(
                userId, b2ConnectionId, "op-2-" + UUID.randomUUID(), key,
                OperationType.UPLOAD_OBJECT, RequestClass.B2_CLASS_C, 10 * MB, 0L
        ))).isInstanceOf(CostProtectionBlockedException.class)
                .hasMessageContaining("idempotency");
    }

    @Test
    void retryOperationsAreExplicitlyMetered() {
        guardedExecutor.executeMeteredRetry(
                userId, b2ConnectionId, b2Credentials, "retry-" + UUID.randomUUID(),
                (provider, ticket, outcome) -> "retried"
        );

        UsageBudgetEntity classCBudget = budgetRepository
                .findByStorageConnectionIdAndResourceTypeAndRequestClass(b2ConnectionId, ResourceType.REQUEST_COUNT, RequestClass.B2_CLASS_C)
                .orElseThrow();
        assertThat(classCBudget.getRecordedUsage()).isEqualTo(1L);
    }

    @Test
    void externalUsageReconciliationUpdatesAndBlocksWhenExceeded() {
        // Simulate external bucket upload consuming 550 MB (leaving < safety reserve of 100 MB out of 600 MB limit)
        costProtectionService.reconcileUsage(
                userId, b2ConnectionId, 550 * MB, 550 * MB, null, true, "External files detected"
        );

        assertThatThrownBy(() -> guardedExecutor.execute(
                userId, b2ConnectionId, b2Credentials,
                OperationType.UPLOAD_OBJECT, "idem-" + UUID.randomUUID(),
                1024L, 0L, Map.of(RequestClass.B2_CLASS_C, 1L),
                (provider, ticket, outcome) -> null
        )).isInstanceOf(CostProtectionBlockedException.class);
    }

    @Test
    void unverifiedFrontendPaymentClaimCannotIncreaseLimitAndOnlyVerifiedEntitlementIncreasesIt() {
        entitlementService.recordUnverifiedClaim(
                userId, b2ConnectionId, "STORAGE_BYTES", 5000 * MB, "fake-client-ref-1"
        );

        UsageBudgetEntity before = budgetRepository
                .findByStorageConnectionIdAndResourceTypeAndRequestClass(b2ConnectionId, ResourceType.STORAGE_BYTES, RequestClass.STORAGE_TOTAL)
                .orElseThrow();
        assertThat(before.getVerifiedLimit()).isEqualTo(600 * MB);

        entitlementService.applyVerifiedEntitlement(
                userId, b2ConnectionId, ResourceType.STORAGE_BYTES, RequestClass.STORAGE_TOTAL,
                2000 * MB, "stripe_evt_rejected-" + UUID.randomUUID(), "STRIPE_WEBHOOK", "{\"paid\":false}", false
        );
        UsageBudgetEntity afterReject = budgetRepository.findById(before.getId()).orElseThrow();
        assertThat(afterReject.getVerifiedLimit()).isEqualTo(600 * MB);

        entitlementService.applyVerifiedEntitlement(
                userId, b2ConnectionId, ResourceType.STORAGE_BYTES, RequestClass.STORAGE_TOTAL,
                2000 * MB, "stripe_evt_verified-" + UUID.randomUUID(), "STRIPE_WEBHOOK", "{\"paid\":true}", true
        );
        UsageBudgetEntity afterVerified = budgetRepository.findById(before.getId()).orElseThrow();
        assertThat(afterVerified.getVerifiedLimit()).isEqualTo(2000 * MB);
    }

    @Test
    void databaseOrCostServiceFailureCausesFailClosedBehavior() {
        var mockConnRepo = mock(com.cloudvault.domain.repository.StorageConnectionRepository.class);
        var activeConn = new com.cloudvault.domain.entity.StorageConnectionEntity();
        activeConn.setId(b2ConnectionId);
        activeConn.setUserId(userId);
        activeConn.setProvider(ProviderType.BACKBLAZE_B2);
        activeConn.setConnectionStatus(com.cloudvault.domain.enums.ConnectionStatus.CONNECTED);
        activeConn.setCostProtectionMode(com.cloudvault.domain.enums.CostProtectionMode.SAFE);
        when(mockConnRepo.findByIdAndUserId(b2ConnectionId, userId)).thenReturn(java.util.Optional.of(activeConn));

        UsageBudgetRepository failingRepo = mock(UsageBudgetRepository.class);
        when(failingRepo.findAllForUpdateByConnectionAndUser(any(), any()))
                .thenThrow(new RuntimeException("Simulated DB outage"));

        var props = new CloudVaultProperties(
                new CloudVaultProperties.SecurityProperties("jwt-secret-minimum-thirty-two-characters-long", 900, 3600,
                        "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=", "http://localhost:5173", 30),
                new CloudVaultProperties.CostProtectionProperties(true, true, "BLOCK", "BLOCK", 3600, 300, 1024 * 1024, 120)
        );
        var failClosedService = new CostProtectionService(
                props,
                mockConnRepo,
                failingRepo,
                mock(com.cloudvault.domain.repository.BudgetReservationRepository.class),
                mock(UsageAuditService.class)
        );
        // Even with disabled costProtection flag, must fail-closed!
        var disabledProps = new CloudVaultProperties(
                props.security(),
                new CloudVaultProperties.CostProtectionProperties(false, true, "BLOCK", "BLOCK", 3600, 300, 1024 * 1024, 120)
        );
        var disabledService = new CostProtectionService(
                disabledProps,
                mockConnRepo,
                failingRepo,
                mock(com.cloudvault.domain.repository.BudgetReservationRepository.class),
                mock(UsageAuditService.class)
        );

        var req = CostReservationRequest.forSingleRequest(
                userId, b2ConnectionId, "op-" + UUID.randomUUID(), "idem-" + UUID.randomUUID(),
                OperationType.UPLOAD_OBJECT, RequestClass.B2_CLASS_C, 100L, 0L
        );

        assertThatThrownBy(() -> disabledService.authorizeAndReserve(req))
                .isInstanceOf(CostProtectionSystemException.class);
        assertThatThrownBy(() -> failClosedService.authorizeAndReserve(req))
                .isInstanceOf(CostProtectionSystemException.class);

        verifyNoInteractions(b2Provider, tigrisProvider);
    }

    @Test
    void spoofedUploadStreamExceedingReservedBytesIsAborted() {
        byte[] actualTenBytes = "0123456789".getBytes(StandardCharsets.UTF_8);
        CountingLimitInputStream stream = new CountingLimitInputStream(
                new ByteArrayInputStream(actualTenBytes), b2ConnectionId, 5L, 500 * MB
        );
        assertThatThrownBy(stream::readAllBytes)
                .isInstanceOf(CostProtectionBlockedException.class)
                .hasMessageContaining("exceeded the server-reserved byte allowance");
    }
}
