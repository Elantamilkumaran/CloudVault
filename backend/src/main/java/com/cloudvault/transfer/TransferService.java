package com.cloudvault.transfer;

import com.cloudvault.common.exception.BadRequestException;
import com.cloudvault.common.exception.CostProtectionBlockedException;
import com.cloudvault.common.exception.ResourceNotFoundException;
import com.cloudvault.connection.StorageConnectionService;
import com.cloudvault.cost.CostProtectionService;
import com.cloudvault.cost.CostReservationRequest;
import com.cloudvault.cost.CostReservationTicket;
import com.cloudvault.cost.CountingLimitInputStream;
import com.cloudvault.domain.entity.FileEntity;
import com.cloudvault.domain.entity.FileTransferEntity;
import com.cloudvault.domain.entity.FolderEntity;
import com.cloudvault.domain.entity.StorageConnectionEntity;
import com.cloudvault.domain.enums.OperationType;
import com.cloudvault.domain.enums.RequestClass;
import com.cloudvault.domain.enums.TransferStatus;
import com.cloudvault.domain.enums.TransferType;
import com.cloudvault.domain.repository.FileRepository;
import com.cloudvault.domain.repository.FileTransferRepository;
import com.cloudvault.domain.repository.FolderRepository;
import com.cloudvault.storage.provider.ProviderCredentials;
import com.cloudvault.storage.provider.ProviderRequestClassifier;
import com.cloudvault.storage.provider.StorageProvider;
import com.cloudvault.storage.provider.StorageProviderModels.DownloadedObject;
import com.cloudvault.storage.provider.StorageProviderModels.MultipartPartResult;
import com.cloudvault.storage.provider.StorageProviderModels.ObjectMetadata;
import com.cloudvault.storage.provider.StorageProviderRegistry;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class TransferService {

    private static final long MULTIPART_THRESHOLD_BYTES = 5L * 1024L * 1024L;
    private static final int PART_SIZE_BYTES = 5 * 1024 * 1024;

    private final FileTransferRepository transferRepository;
    private final FileRepository fileRepository;
    private final FolderRepository folderRepository;
    private final StorageConnectionService connectionService;
    private final CostProtectionService costProtectionService;
    private final StorageProviderRegistry providerRegistry;
    private final ProviderRequestClassifier classifier;
    private final Map<UUID, AtomicBoolean> cancellationFlags = new ConcurrentHashMap<>();

    public TransferService(FileTransferRepository transferRepository,
                           FileRepository fileRepository,
                           FolderRepository folderRepository,
                           StorageConnectionService connectionService,
                           CostProtectionService costProtectionService,
                           StorageProviderRegistry providerRegistry,
                           ProviderRequestClassifier classifier) {
        this.transferRepository = transferRepository;
        this.fileRepository = fileRepository;
        this.folderRepository = folderRepository;
        this.connectionService = connectionService;
        this.costProtectionService = costProtectionService;
        this.providerRegistry = providerRegistry;
        this.classifier = classifier;
    }

    public List<TransferDto> listTransfers(UUID userId) {
        return transferRepository.findAllByUserIdOrderByCreatedAtDesc(userId)
                .stream()
                .map(this::toDto)
                .toList();
    }

    public TransferDto getTransfer(UUID userId, UUID transferId) {
        FileTransferEntity transfer = transferRepository.findByIdAndUserId(transferId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Transfer not found."));
        return toDto(transfer);
    }

    public TransferDto cancelTransfer(UUID userId, UUID transferId) {
        FileTransferEntity transfer = transferRepository.findByIdAndUserId(transferId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Transfer not found."));
        cancellationFlags.computeIfAbsent(transferId, ignored -> new AtomicBoolean(false)).set(true);
        if (transfer.getStatus() == TransferStatus.PENDING || transfer.getStatus() == TransferStatus.IN_PROGRESS) {
            transfer.setStatus(TransferStatus.CANCELLED);
            transfer.setErrorMessage("Cancelled by user");
            transferRepository.save(transfer);
        }
        return toDto(transfer);
    }

    public TransferDto executeTransfer(UUID userId, CreateTransferRequest request) {
        FileEntity sourceFile = fileRepository.findByIdAndUserId(request.sourceFileId(), userId)
                .orElseThrow(() -> new ResourceNotFoundException("Source file not found."));
        StorageConnectionEntity sourceConn = connectionService.requireOwnedConnection(userId, sourceFile.getStorageConnectionId());
        StorageConnectionEntity destConn = connectionService.requireOwnedConnection(userId, request.destinationConnectionId());

        if (sourceConn.getId().equals(destConn.getId()) && request.destinationFolderId() == null) {
            throw new BadRequestException("Select a different destination provider or folder.");
        }

        String destPrefix = "";
        if (request.destinationFolderId() != null) {
            FolderEntity destFolder = folderRepository.findByIdAndUserId(request.destinationFolderId(), userId)
                    .orElseThrow(() -> new ResourceNotFoundException("Destination folder not found."));
            if (!destFolder.getStorageConnectionId().equals(destConn.getId())) {
                throw new BadRequestException("Destination folder does not belong to destination connection.");
            }
            destPrefix = destFolder.getPrefixPath();
        }

        String destKey = destPrefix + sourceFile.getFileName();
        long fileSize = Math.max(0L, sourceFile.getFileSize());

        FileTransferEntity transfer = new FileTransferEntity();
        transfer.setUserId(userId);
        transfer.setSourceConnectionId(sourceConn.getId());
        transfer.setDestinationConnectionId(destConn.getId());
        transfer.setSourceFileId(sourceFile.getId());
        transfer.setSourceObjectKey(sourceFile.getObjectKey());
        transfer.setDestinationObjectKey(destKey);
        transfer.setTransferType(request.transferType());
        transfer.setStatus(TransferStatus.PENDING);
        transfer.setTotalBytes(fileSize);
        transfer.setTransferredBytes(0L);
        transferRepository.save(transfer);

        AtomicBoolean cancelFlag = new AtomicBoolean(false);
        cancellationFlags.put(transfer.getId(), cancelFlag);

        String srcOpId = "xfer-src-" + transfer.getId();
        String dstOpId = "xfer-dst-" + transfer.getId();

        Map<RequestClass, Long> srcReqCounts = buildSourceRequestCounts(sourceConn.getProvider(), request.transferType());
        Map<RequestClass, Long> dstReqCounts = buildDestinationRequestCounts(destConn.getProvider(), fileSize);

        CostReservationTicket srcTicket = null;
        CostReservationTicket dstTicket = null;
        long actualBandwidth = 0L;
        long actualDestBytes = 0L;
        Map<RequestClass, Long> spentSrcRequests = new EnumMap<>(RequestClass.class);
        Map<RequestClass, Long> spentDstRequests = new EnumMap<>(RequestClass.class);

        try {
            // 1. Reserve source egress + read requests (and delete if MOVE) BEFORE starting transfer
            srcTicket = costProtectionService.authorizeAndReserve(new CostReservationRequest(
                    userId,
                    sourceConn.getId(),
                    srcOpId,
                    "idem-" + srcOpId,
                    request.transferType() == TransferType.MOVE ? OperationType.CROSS_PROVIDER_MOVE : OperationType.CROSS_PROVIDER_COPY,
                    0L,
                    fileSize,
                    srcReqCounts
            ));

            // 2. Reserve destination storage + write + head verification requests BEFORE starting transfer
            dstTicket = costProtectionService.authorizeAndReserve(new CostReservationRequest(
                    userId,
                    destConn.getId(),
                    dstOpId,
                    "idem-" + dstOpId,
                    request.transferType() == TransferType.MOVE ? OperationType.CROSS_PROVIDER_MOVE : OperationType.CROSS_PROVIDER_COPY,
                    fileSize,
                    0L,
                    dstReqCounts
            ));

            transfer.setStatus(TransferStatus.IN_PROGRESS);
            transferRepository.save(transfer);

            ProviderCredentials srcCreds = connectionService.decryptCredentials(sourceConn);
            ProviderCredentials dstCreds = connectionService.decryptCredentials(destConn);
            StorageProvider srcProvider = providerRegistry.getProvider(sourceConn.getProvider());
            StorageProvider dstProvider = providerRegistry.getProvider(destConn.getProvider());

            // 3. Verify source exists
            ObjectMetadata sourceMeta = srcProvider.headObject(srcCreds, sourceFile.getObjectKey());
            spentSrcRequests.merge(classifier.classify(sourceConn.getProvider(), OperationType.HEAD_OBJECT), 1L, Long::sum);

            long verifiedSourceSize = sourceMeta.contentLength();
            if (verifiedSourceSize > dstTicket.reservedStorageBytes()) {
                throw new CostProtectionBlockedException(
                        "TRANSFER_SIZE_MISMATCH",
                        "Source object size exceeds reserved destination storage budget.",
                        destConn.getId(),
                        com.cloudvault.domain.enums.ResourceType.STORAGE_BYTES,
                        RequestClass.STORAGE_TOTAL,
                        verifiedSourceSize,
                        dstTicket.remainingSafeStorageAfterReservation()
                );
            }

            // 4. Stream from source to destination without loading full file into memory
            String uploadETag;
            try (DownloadedObject downloaded = srcProvider.getObjectStream(srcCreds, sourceFile.getObjectKey(), null, null)) {
                spentSrcRequests.merge(classifier.classify(sourceConn.getProvider(), OperationType.DOWNLOAD_OBJECT), 1L, Long::sum);
                CountingLimitInputStream bounded = new CountingLimitInputStream(
                        downloaded.inputStream(),
                        destConn.getId(),
                        dstTicket.reservedStorageBytes(),
                        dstTicket.remainingSafeStorageAfterReservation()
                );

                if (verifiedSourceSize <= MULTIPART_THRESHOLD_BYTES) {
                    var putRes = dstProvider.putObject(dstCreds, destKey, bounded, verifiedSourceSize, sourceFile.getContentType());
                    spentDstRequests.merge(classifier.classify(destConn.getProvider(), OperationType.UPLOAD_OBJECT), 1L, Long::sum);
                    uploadETag = putRes.eTag();
                    long transferred = bounded.getBytesRead() > 0 ? bounded.getBytesRead() : putRes.bytesUploaded();
                    actualBandwidth = transferred;
                    actualDestBytes = transferred;
                    transfer.setTransferredBytes(actualDestBytes);
                    transferRepository.save(transfer);
                } else {
                    uploadETag = streamMultipartCrossProvider(
                            dstProvider, dstCreds, destKey, sourceFile.getContentType(),
                            bounded, verifiedSourceSize, cancelFlag, transfer, spentDstRequests, destConn.getProvider()
                    );
                    actualBandwidth = bounded.getBytesRead();
                    actualDestBytes = bounded.getBytesRead();
                }
            }

            if (cancelFlag.get()) {
                throw new IllegalStateException("Transfer cancelled by user");
            }

            // 5. Verify destination integrity BEFORE any source deletion
            transfer.setStatus(TransferStatus.VERIFYING);
            transferRepository.save(transfer);

            ObjectMetadata destMeta = dstProvider.headObject(dstCreds, destKey);
            spentDstRequests.merge(classifier.classify(destConn.getProvider(), OperationType.HEAD_OBJECT), 1L, Long::sum);
            if (destMeta.contentLength() != verifiedSourceSize) {
                throw new IllegalStateException("Destination integrity verification failed: size mismatch");
            }

            // 6. Save destination FileEntity
            FileEntity destEntity = fileRepository.findByStorageConnectionIdAndObjectKey(destConn.getId(), destKey)
                    .orElseGet(FileEntity::new);
            destEntity.setUserId(userId);
            destEntity.setStorageConnectionId(destConn.getId());
            destEntity.setFolderId(request.destinationFolderId());
            destEntity.setObjectKey(destKey);
            destEntity.setFileName(sourceFile.getFileName());
            destEntity.setContentType(sourceFile.getContentType());
            destEntity.setFileSize(verifiedSourceSize);
            destEntity.setChecksum(uploadETag);
            destEntity.setLastModified(Instant.now());
            fileRepository.save(destEntity);

            // 7. Only if MOVE AND destination integrity verified -> delete source
            if (request.transferType() == TransferType.MOVE) {
                srcProvider.deleteObject(srcCreds, sourceFile.getObjectKey());
                spentSrcRequests.merge(classifier.classify(sourceConn.getProvider(), OperationType.DELETE_OBJECT), 1L, Long::sum);
                transfer.setSourceFileId(null);
                transferRepository.saveAndFlush(transfer);
                fileRepository.delete(sourceFile);
                costProtectionService.recordStorageFreed(userId, sourceConn.getId(), verifiedSourceSize);
            }

            costProtectionService.commitReservation(srcOpId, userId, 0L, actualBandwidth, spentSrcRequests);
            costProtectionService.commitReservation(dstOpId, userId, actualDestBytes, 0L, spentDstRequests);

            transfer.setStatus(TransferStatus.COMPLETED);
            transfer.setTransferredBytes(verifiedSourceSize);
            transferRepository.save(transfer);
            return toDto(transfer);
        } catch (CostProtectionBlockedException ex) {
            if (srcTicket != null) {
                costProtectionService.releaseReservation(srcOpId, userId, ex.getMessage(), actualBandwidth, spentSrcRequests);
            }
            if (dstTicket != null) {
                costProtectionService.releaseReservation(dstOpId, userId, ex.getMessage(), 0L, spentDstRequests);
            }
            transfer.setStatus(TransferStatus.BLOCKED);
            transfer.setErrorMessage(ex.getMessage());
            transferRepository.save(transfer);
            throw ex;
        } catch (Exception ex) {
            if (srcTicket != null) {
                costProtectionService.releaseReservation(srcOpId, userId, ex.getMessage(), actualBandwidth, spentSrcRequests);
            }
            if (dstTicket != null) {
                costProtectionService.releaseReservation(dstOpId, userId, ex.getMessage(), 0L, spentDstRequests);
            }
            transfer.setStatus(cancelFlag.get() ? TransferStatus.CANCELLED : TransferStatus.FAILED);
            transfer.setErrorMessage(ex.getMessage());
            transferRepository.save(transfer);
            throw new BadRequestException("Transfer failed safely: " + ex.getMessage());
        } finally {
            cancellationFlags.remove(transfer.getId());
        }
    }

    private String streamMultipartCrossProvider(StorageProvider dstProvider,
                                                ProviderCredentials dstCreds,
                                                String destKey,
                                                String contentType,
                                                InputStream inputStream,
                                                long totalSize,
                                                AtomicBoolean cancelFlag,
                                                FileTransferEntity transfer,
                                                Map<RequestClass, Long> spentDstRequests,
                                                com.cloudvault.domain.enums.ProviderType destProviderType) throws Exception {
        String uploadId = dstProvider.initiateMultipartUpload(dstCreds, destKey, contentType);
        spentDstRequests.merge(classifier.classify(destProviderType, OperationType.MULTIPART_INITIATE), 1L, Long::sum);
        List<MultipartPartResult> completedParts = new ArrayList<>();
        byte[] buffer = new byte[PART_SIZE_BYTES];
        int partNumber = 1;
        long totalSent = 0L;

        try {
            while (totalSent < totalSize) {
                if (cancelFlag.get()) {
                    throw new IllegalStateException("Transfer cancelled during multipart stream");
                }
                int filled = readFullyUpTo(inputStream, buffer);
                if (filled <= 0) {
                    break;
                }
                MultipartPartResult partRes = dstProvider.uploadPart(
                        dstCreds, destKey, uploadId, partNumber,
                        new ByteArrayInputStream(buffer, 0, filled), filled
                );
                spentDstRequests.merge(classifier.classify(destProviderType, OperationType.MULTIPART_UPLOAD_PART), 1L, Long::sum);
                completedParts.add(partRes);
                partNumber++;
                totalSent += filled;
                transfer.setTransferredBytes(totalSent);
                transferRepository.save(transfer);
            }
            var completeRes = dstProvider.completeMultipartUpload(dstCreds, destKey, uploadId, completedParts);
            spentDstRequests.merge(classifier.classify(destProviderType, OperationType.MULTIPART_COMPLETE), 1L, Long::sum);
            return completeRes.eTag();
        } catch (Exception ex) {
            try {
                dstProvider.abortMultipartUpload(dstCreds, destKey, uploadId);
                spentDstRequests.merge(classifier.classify(destProviderType, OperationType.MULTIPART_ABORT), 1L, Long::sum);
            } catch (Exception ignored) {}
            throw ex;
        }
    }

    private int readFullyUpTo(InputStream in, byte[] buf) throws Exception {
        int offset = 0;
        while (offset < buf.length) {
            int r = in.read(buf, offset, buf.length - offset);
            if (r == -1) break;
            offset += r;
        }
        return offset;
    }

    private Map<RequestClass, Long> buildSourceRequestCounts(com.cloudvault.domain.enums.ProviderType provider, TransferType type) {
        Map<RequestClass, Long> counts = new EnumMap<>(RequestClass.class);
        counts.merge(classifier.classify(provider, OperationType.HEAD_OBJECT), 1L, Long::sum);
        counts.merge(classifier.classify(provider, OperationType.DOWNLOAD_OBJECT), 1L, Long::sum);
        if (type == TransferType.MOVE) {
            counts.merge(classifier.classify(provider, OperationType.DELETE_OBJECT), 1L, Long::sum);
        }
        return counts;
    }

    private Map<RequestClass, Long> buildDestinationRequestCounts(com.cloudvault.domain.enums.ProviderType provider, long sizeBytes) {
        Map<RequestClass, Long> counts = new EnumMap<>(RequestClass.class);
        if (sizeBytes <= MULTIPART_THRESHOLD_BYTES) {
            counts.merge(classifier.classify(provider, OperationType.UPLOAD_OBJECT), 1L, Long::sum);
        } else {
            long parts = Math.max(1L, (sizeBytes + PART_SIZE_BYTES - 1) / PART_SIZE_BYTES);
            counts.merge(classifier.classify(provider, OperationType.MULTIPART_INITIATE), 1L, Long::sum);
            counts.merge(classifier.classify(provider, OperationType.MULTIPART_UPLOAD_PART), parts, Long::sum);
            counts.merge(classifier.classify(provider, OperationType.MULTIPART_COMPLETE), 1L, Long::sum);
            counts.merge(classifier.classify(provider, OperationType.MULTIPART_ABORT), 1L, Long::sum);
        }
        counts.merge(classifier.classify(provider, OperationType.HEAD_OBJECT), 1L, Long::sum);
        return counts;
    }

    public TransferDto toDto(FileTransferEntity t) {
        return new TransferDto(
                t.getId(),
                t.getSourceConnectionId(),
                t.getDestinationConnectionId(),
                t.getSourceFileId(),
                t.getSourceObjectKey(),
                t.getDestinationObjectKey(),
                t.getTransferType(),
                t.getStatus(),
                t.getTotalBytes(),
                t.getTransferredBytes(),
                t.getErrorMessage(),
                t.getCreatedAt(),
                t.getUpdatedAt()
        );
    }

    public record CreateTransferRequest(
            @NotNull UUID sourceFileId,
            @NotNull UUID destinationConnectionId,
            UUID destinationFolderId,
            @NotNull TransferType transferType
    ) {}

    public record TransferDto(
            UUID id,
            UUID sourceConnectionId,
            UUID destinationConnectionId,
            UUID sourceFileId,
            String sourceObjectKey,
            String destinationObjectKey,
            TransferType transferType,
            TransferStatus status,
            long totalBytes,
            long transferredBytes,
            String errorMessage,
            Instant createdAt,
            Instant updatedAt
    ) {}
}
