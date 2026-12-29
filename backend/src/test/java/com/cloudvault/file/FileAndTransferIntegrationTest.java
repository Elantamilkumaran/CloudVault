package com.cloudvault.file;

import com.cloudvault.common.exception.BadRequestException;
import com.cloudvault.common.exception.CostProtectionBlockedException;
import com.cloudvault.connection.ConnectionDtos.AllowanceConfig;
import com.cloudvault.connection.ConnectionDtos.CreateConnectionRequest;
import com.cloudvault.connection.StorageConnectionService;
import com.cloudvault.domain.entity.UsageBudgetEntity;
import com.cloudvault.domain.entity.UserEntity;
import com.cloudvault.domain.enums.ProviderType;
import com.cloudvault.domain.enums.RequestClass;
import com.cloudvault.domain.enums.ResourceType;
import com.cloudvault.domain.enums.TransferStatus;
import com.cloudvault.domain.enums.TransferType;
import com.cloudvault.domain.repository.FileRepository;
import com.cloudvault.domain.repository.UsageBudgetRepository;
import com.cloudvault.domain.repository.UserRepository;
import com.cloudvault.security.JwtService;
import com.cloudvault.storage.provider.BackblazeB2StorageProvider;
import com.cloudvault.storage.provider.StorageProviderModels.CopyObjectResult;
import com.cloudvault.storage.provider.StorageProviderModels.DownloadedObject;
import com.cloudvault.storage.provider.StorageProviderModels.ObjectMetadata;
import com.cloudvault.storage.provider.StorageProviderModels.UploadObjectResult;
import com.cloudvault.storage.provider.TigrisStorageProvider;
import com.cloudvault.transfer.TransferService;
import com.cloudvault.transfer.TransferService.CreateTransferRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FileAndTransferIntegrationTest {

    private static final long KB = 1024L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private StorageConnectionService connectionService;

    @Autowired
    private FileService fileService;

    @Autowired
    private TransferService transferService;

    @Autowired
    private FileRepository fileRepository;

    @Autowired
    private UsageBudgetRepository budgetRepository;

    @MockitoBean
    private BackblazeB2StorageProvider b2Provider;

    @MockitoBean
    private TigrisStorageProvider tigrisProvider;

    private UUID userId;
    private String accessToken;
    private UUID b2ConnectionId;
    private UUID tigrisConnectionId;

    @BeforeEach
    void setUp() {
        when(b2Provider.getProviderType()).thenReturn(ProviderType.BACKBLAZE_B2);
        when(tigrisProvider.getProviderType()).thenReturn(ProviderType.TIGRIS);

        UserEntity user = new UserEntity();
        user.setName("MultiCloud User");
        user.setEmail("multicloud-" + UUID.randomUUID() + "@cloudvault.local");
        user.setPasswordHash("hashed");
        user.setRole("USER");
        userRepository.save(user);
        this.userId = user.getId();
        this.accessToken = jwtService.generateAccessToken(userId, user.getEmail(), "USER");

        // B2: 100 KB limit - 10 KB reserve = 90 KB safe storage; 100 KB bandwidth - 10 KB reserve = 90 KB safe
        var b2Allowance = new AllowanceConfig(
                100 * KB, 10 * KB,
                100 * KB, 10 * KB,
                200L, 20L,
                200L, 20L,
                200L, 20L,
                "TEST_B2", "B2 Test"
        );
        b2ConnectionId = connectionService.createConnection(userId, new CreateConnectionRequest(
                ProviderType.BACKBLAZE_B2, "B2-" + UUID.randomUUID(), "c1test",
                "https://s3.us-east-005.backblazeb2.com", "us-east-005", "k1", "s1", true, b2Allowance
        )).id();

        // Tigris: 50 KB limit - 10 KB reserve = 40 KB safe storage
        var tigrisAllowance = new AllowanceConfig(
                50 * KB, 10 * KB,
                100 * KB, 10 * KB,
                200L, 20L,
                200L, 20L,
                200L, 20L,
                "TEST_TIGRIS", "Tigris Test"
        );
        tigrisConnectionId = connectionService.createConnection(userId, new CreateConnectionRequest(
                ProviderType.TIGRIS, "Tigris-" + UUID.randomUUID(), "cloudvault-test-tigris",
                "https://t3.storage.dev", "auto", "k2", "s2", true, tigrisAllowance
        )).id();
    }

    @Test
    void uploadAndDownloadViaHttpEnforceCostProtection() throws Exception {
        byte[] content = "hello-cloudvault-data".getBytes(StandardCharsets.UTF_8);
        when(b2Provider.putObject(any(), anyString(), any(), anyLong(), anyString()))
                .thenReturn(new UploadObjectResult("notes.txt", "etag-notes", content.length));

        // 1. Over-limit upload blocked at HTTP layer (403 COST_PROTECTION_BLOCKED)
        byte[] oversized = new byte[95 * 1024];
        MockMultipartFile tooBig = new MockMultipartFile("files", "too-big.bin", "application/octet-stream", oversized);
        mockMvc.perform(multipart("/api/files/upload")
                        .file(tooBig)
                        .param("connectionId", b2ConnectionId.toString())
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COST_PROTECTION_BLOCKED"));

        verify(b2Provider, never()).putObject(any(), anyString(), any(), anyLong(), anyString());

        // 2. Valid upload succeeds
        MockMultipartFile validFile = new MockMultipartFile("files", "notes.txt", "text/plain", content);
        String uploadJson = mockMvc.perform(multipart("/api/files/upload")
                        .file(validFile)
                        .param("connectionId", b2ConnectionId.toString())
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].fileName").value("notes.txt"))
                .andReturn().getResponse().getContentAsString();

        String fileId = objectMapper.readTree(uploadJson).get(0).get("id").asText();

        // 3. Download streams through cost protection
        when(b2Provider.getObjectStream(any(), anyString(), any(), any()))
                .thenReturn(new DownloadedObject(
                        new ByteArrayInputStream(content), content.length, content.length,
                        "text/plain", "etag-notes", Instant.now(), false, 0L, content.length - 1
                ));
        mockMvc.perform(get("/api/files/" + fileId + "/download")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk());
    }

    @Test
    void renameNeverDeletesSourceIfDestinationVerificationFails() {
        byte[] data = "important-file".getBytes(StandardCharsets.UTF_8);
        when(b2Provider.putObject(any(), anyString(), any(), anyLong(), anyString()))
                .thenReturn(new UploadObjectResult("doc.txt", "etag-1", data.length));
        var uploaded = fileService.uploadFiles(userId, b2ConnectionId, null,
                java.util.List.of(new MockMultipartFile("files", "doc.txt", "text/plain", data))).getFirst();

        when(b2Provider.copyObjectSameProvider(any(), anyString(), anyString()))
                .thenReturn(new CopyObjectResult("renamed.txt", "etag-2"));
        // Simulate corrupt/mismatched copy size on HEAD
        when(b2Provider.headObject(any(), anyString()))
                .thenReturn(new ObjectMetadata("renamed.txt", 1L, "text/plain", "etag-2", Instant.now()));

        assertThatThrownBy(() -> fileService.renameFile(userId, uploaded.id(), "renamed.txt"))
                .isInstanceOf(IllegalStateException.class);

        verify(b2Provider, never()).deleteObject(any(), anyString());
    }

    @Test
    void crossProviderTransferValidatesBothProvidersAndNeverDeletesSourceOnVerifyFailure() {
        byte[] payload = new byte[20 * 1024]; // 20 KB
        when(b2Provider.putObject(any(), anyString(), any(), anyLong(), anyString()))
                .thenReturn(new UploadObjectResult("dataset.bin", "etag-src", payload.length));

        var sourceFile = fileService.uploadFiles(userId, b2ConnectionId, null,
                java.util.List.of(new MockMultipartFile("files", "dataset.bin", "application/octet-stream", payload))).getFirst();

        // 1. Move blocked when destination (Tigris) lacks storage (consume 35 KB of 40 KB safe Tigris limit)
        UsageBudgetEntity tigrisStorage = budgetRepository
                .findByStorageConnectionIdAndResourceTypeAndRequestClass(tigrisConnectionId, ResourceType.STORAGE_BYTES, RequestClass.STORAGE_TOTAL)
                .orElseThrow();
        tigrisStorage.setRecordedUsage(35 * KB);
        tigrisStorage.recalculateRemainingSafeAllowance();
        budgetRepository.save(tigrisStorage);

        assertThatThrownBy(() -> transferService.executeTransfer(
                userId, new CreateTransferRequest(sourceFile.id(), tigrisConnectionId, null, TransferType.MOVE)))
                .isInstanceOf(CostProtectionBlockedException.class);
        verify(b2Provider, never()).deleteObject(any(), anyString());

        // Restore Tigris free budget (re-fetch latest version after blocked transfer)
        tigrisStorage = budgetRepository
                .findByStorageConnectionIdAndResourceTypeAndRequestClass(tigrisConnectionId, ResourceType.STORAGE_BYTES, RequestClass.STORAGE_TOTAL)
                .orElseThrow();
        tigrisStorage.setRecordedUsage(0L);
        tigrisStorage.recalculateRemainingSafeAllowance();
        budgetRepository.save(tigrisStorage);

        // 2. If destination integrity check fails, MOVE must NOT delete source on B2
        when(b2Provider.headObject(any(), anyString()))
                .thenReturn(new ObjectMetadata("dataset.bin", payload.length, "application/octet-stream", "etag-src", Instant.now()));
        when(b2Provider.getObjectStream(any(), anyString(), any(), any()))
                .thenReturn(new DownloadedObject(new ByteArrayInputStream(payload), payload.length, payload.length,
                        "application/octet-stream", "etag-src", Instant.now(), false, 0, payload.length - 1));
        when(tigrisProvider.putObject(any(), anyString(), any(), anyLong(), anyString()))
                .thenReturn(new UploadObjectResult("dataset.bin", "etag-dst", payload.length));
        when(tigrisProvider.headObject(any(), anyString()))
                .thenReturn(new ObjectMetadata("dataset.bin", 123L, "application/octet-stream", "etag-dst", Instant.now()));

        assertThatThrownBy(() -> transferService.executeTransfer(
                userId, new CreateTransferRequest(sourceFile.id(), tigrisConnectionId, null, TransferType.MOVE)))
                .isInstanceOf(BadRequestException.class);
        verify(b2Provider, never()).deleteObject(any(), anyString());

        // 3. Valid cross-provider MOVE verifies integrity, deletes source, frees B2 storage, updates Tigris storage
        when(b2Provider.getObjectStream(any(), anyString(), any(), any()))
                .thenReturn(new DownloadedObject(new ByteArrayInputStream(payload), payload.length, payload.length,
                        "application/octet-stream", "etag-src", Instant.now(), false, 0, payload.length - 1));
        when(tigrisProvider.headObject(any(), anyString()))
                .thenReturn(new ObjectMetadata("dataset.bin", payload.length, "application/octet-stream", "etag-dst", Instant.now()));

        var completed = transferService.executeTransfer(
                userId, new CreateTransferRequest(sourceFile.id(), tigrisConnectionId, null, TransferType.MOVE));
        assertThat(completed.status()).isEqualTo(TransferStatus.COMPLETED);
        verify(b2Provider).deleteObject(any(), anyString());

        assertThat(fileRepository.findById(sourceFile.id())).isEmpty();
        UsageBudgetEntity b2StorageAfter = budgetRepository
                .findByStorageConnectionIdAndResourceTypeAndRequestClass(b2ConnectionId, ResourceType.STORAGE_BYTES, RequestClass.STORAGE_TOTAL)
                .orElseThrow();
        assertThat(b2StorageAfter.getRecordedUsage()).isZero();

        UsageBudgetEntity tigrisStorageAfter = budgetRepository
                .findByStorageConnectionIdAndResourceTypeAndRequestClass(tigrisConnectionId, ResourceType.STORAGE_BYTES, RequestClass.STORAGE_TOTAL)
                .orElseThrow();
        assertThat(tigrisStorageAfter.getRecordedUsage()).isEqualTo(payload.length);
    }
}
