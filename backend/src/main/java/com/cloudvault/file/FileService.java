package com.cloudvault.file;

import com.cloudvault.common.exception.BadRequestException;
import com.cloudvault.common.exception.CostProtectionBlockedException;
import com.cloudvault.common.exception.ResourceNotFoundException;
import com.cloudvault.config.CloudVaultProperties;
import com.cloudvault.connection.StorageConnectionService;
import com.cloudvault.cost.CostProtectionService;
import com.cloudvault.cost.CountingLimitInputStream;
import com.cloudvault.cost.GuardedStorageExecutor;
import com.cloudvault.domain.entity.FileEntity;
import com.cloudvault.domain.entity.FolderEntity;
import com.cloudvault.domain.entity.StorageConnectionEntity;
import com.cloudvault.domain.enums.OperationType;
import com.cloudvault.domain.enums.ProviderType;
import com.cloudvault.domain.enums.RequestClass;
import com.cloudvault.domain.enums.TransferType;
import com.cloudvault.domain.repository.FileRepository;
import com.cloudvault.folder.FolderService;
import com.cloudvault.storage.provider.ProviderCredentials;
import com.cloudvault.storage.provider.StorageProviderModels.DownloadedObject;
import com.cloudvault.storage.provider.StorageProviderModels.MultipartPartResult;
import com.cloudvault.storage.provider.StorageProviderModels.UploadObjectResult;
import com.cloudvault.transfer.TransferService;
import com.cloudvault.transfer.TransferService.CreateTransferRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URL;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class FileService {

    private static final long MULTIPART_THRESHOLD_BYTES = 5L * 1024L * 1024L;
    private static final int PART_SIZE_BYTES = 5 * 1024 * 1024;
    private static final Set<String> BLOCKED_EXTENSIONS = Set.of(
            "exe", "bat", "cmd", "com", "msi", "scr", "pif", "vbs", "vbe", "ps1"
    );

    private final FileRepository fileRepository;
    private final FolderService folderService;
    private final StorageConnectionService connectionService;
    private final GuardedStorageExecutor guardedExecutor;
    private final CostProtectionService costProtectionService;
    private final TransferService transferService;
    private final CloudVaultProperties properties;

    public FileService(FileRepository fileRepository,
                       FolderService folderService,
                       StorageConnectionService connectionService,
                       GuardedStorageExecutor guardedExecutor,
                       CostProtectionService costProtectionService,
                       TransferService transferService,
                       CloudVaultProperties properties) {
        this.fileRepository = fileRepository;
        this.folderService = folderService;
        this.connectionService = connectionService;
        this.guardedExecutor = guardedExecutor;
        this.costProtectionService = costProtectionService;
        this.transferService = transferService;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public List<FileDto> listFiles(UUID userId,
                                   UUID connectionId,
                                   UUID folderId,
                                   String search,
                                   boolean starredOnly,
                                   boolean trashedOnly,
                                   boolean recentOnly,
                                   String sortBy,
                                   String sortDir) {
        List<FileEntity> raw;
        if (trashedOnly) {
            raw = fileRepository.findAllByUserIdAndTrashedOrderByLastModifiedDesc(userId, true);
        } else if (starredOnly) {
            raw = fileRepository.findAllByUserIdAndStarredAndTrashedOrderByLastModifiedDesc(userId, true, false);
        } else if (recentOnly) {
            raw = fileRepository.findAllByUserIdAndTrashedOrderByLastModifiedDesc(userId, false);
        } else if (connectionId != null) {
            raw = fileRepository.findAllByUserIdAndStorageConnectionIdAndFolderIdAndTrashedOrderByFileNameAsc(
                    userId, connectionId, folderId, false);
        } else {
            raw = fileRepository.findAllByUserIdAndFolderIdAndTrashedOrderByFileNameAsc(
                    userId, folderId, false);
        }

        Map<UUID, StorageConnectionEntity> connMap = new java.util.HashMap<>();
        connectionService.listConnections(userId); // ensure user query
        var stream = raw.stream();
        if (connectionId != null && (starredOnly || trashedOnly || recentOnly)) {
            stream = stream.filter(f -> f.getStorageConnectionId().equals(connectionId));
        }
        if (search != null && !search.isBlank()) {
            String q = search.trim().toLowerCase(Locale.ROOT);
            stream = stream.filter(f -> f.getFileName().toLowerCase(Locale.ROOT).contains(q));
        }

        Comparator<FileEntity> comparator = switch (sortBy != null ? sortBy : "name") {
            case "size" -> Comparator.comparingLong(FileEntity::getFileSize);
            case "modified" -> Comparator.comparing(FileEntity::getLastModified);
            default -> Comparator.comparing(f -> f.getFileName().toLowerCase(Locale.ROOT));
        };
        if ("desc".equalsIgnoreCase(sortDir)) {
            comparator = comparator.reversed();
        }
        if (!recentOnly) {
            stream = stream.sorted(comparator);
        }

        return stream.map(f -> {
            StorageConnectionEntity conn = connMap.computeIfAbsent(
                    f.getStorageConnectionId(),
                    cid -> connectionService.requireOwnedConnection(userId, cid)
            );
            return toDto(f, conn.getProvider(), conn.getConnectionName());
        }).toList();
    }

    public List<FileDto> uploadFiles(UUID userId,
                                     UUID connectionId,
                                     UUID folderId,
                                     List<MultipartFile> multipartFiles) {
        if (multipartFiles == null || multipartFiles.isEmpty()) {
            throw new BadRequestException("At least one file must be provided.");
        }
        StorageConnectionEntity connection = connectionService.requireOwnedConnection(userId, connectionId);
        ProviderCredentials credentials = connectionService.decryptCredentials(connection);

        String prefix = "";
        if (folderId != null) {
            FolderEntity folder = folderService.requireOwnedFolder(userId, folderId);
            if (!folder.getStorageConnectionId().equals(connection.getId())) {
                throw new BadRequestException("Target folder belongs to a different storage connection.");
            }
            prefix = folder.getPrefixPath();
        }

        List<FileDto> uploaded = new ArrayList<>();
        for (MultipartFile mf : multipartFiles) {
            uploaded.add(uploadSingleFile(userId, connection, credentials, folderId, prefix, mf));
        }
        return uploaded;
    }

    private FileDto uploadSingleFile(UUID userId,
                                     StorageConnectionEntity connection,
                                     ProviderCredentials credentials,
                                     UUID folderId,
                                     String prefix,
                                     MultipartFile file) {
        String safeName = sanitizeFileName(file.getOriginalFilename());
        String contentType = normalizeContentType(file.getContentType(), safeName);
        long declaredSize = Math.max(0L, file.getSize());
        long maxAllowed = properties.costProtection().maxSingleUploadBytes();
        if (declaredSize > maxAllowed) {
            throw new BadRequestException("File '" + safeName + "' exceeds maximum upload size of " + maxAllowed + " bytes.");
        }

        String objectKey = prefix + safeName;
        boolean useMultipart = declaredSize > MULTIPART_THRESHOLD_BYTES;
        Map<RequestClass, Long> reqCounts = new EnumMap<>(RequestClass.class);
        if (useMultipart) {
            long parts = Math.max(1L, (declaredSize + PART_SIZE_BYTES - 1) / PART_SIZE_BYTES);
            reqCounts.merge(guardedExecutor.classify(connection.getProvider(), OperationType.MULTIPART_INITIATE), 1L, Long::sum);
            reqCounts.merge(guardedExecutor.classify(connection.getProvider(), OperationType.MULTIPART_UPLOAD_PART), parts, Long::sum);
            reqCounts.merge(guardedExecutor.classify(connection.getProvider(), OperationType.MULTIPART_COMPLETE), 1L, Long::sum);
            reqCounts.merge(guardedExecutor.classify(connection.getProvider(), OperationType.MULTIPART_ABORT), 1L, Long::sum);
        } else {
            reqCounts.put(guardedExecutor.classify(connection.getProvider(), OperationType.UPLOAD_OBJECT), 1L);
        }

        UploadObjectResult uploadResult = guardedExecutor.execute(
                userId,
                connection.getId(),
                credentials,
                useMultipart ? OperationType.MULTIPART_COMPLETE : OperationType.UPLOAD_OBJECT,
                "upload-" + UUID.randomUUID(),
                declaredSize,
                0L,
                reqCounts,
                (provider, ticket, outcome) -> {
                    try (InputStream rawIn = file.getInputStream();
                         CountingLimitInputStream countingIn = new CountingLimitInputStream(
                                 rawIn, connection.getId(), declaredSize, ticket.remainingSafeStorageAfterReservation())) {
                        UploadObjectResult res;
                        if (!useMultipart) {
                            res = provider.putObject(credentials, objectKey, countingIn, declaredSize, contentType);
                            outcome.setActualStorageBytes(countingIn.getBytesRead());
                            return res;
                        }

                        RequestClass writeClass = guardedExecutor.classify(connection.getProvider(), OperationType.MULTIPART_UPLOAD_PART);
                        long requestsUsed = 0L;
                        String uploadId = provider.initiateMultipartUpload(credentials, objectKey, contentType);
                        requestsUsed++;
                        List<MultipartPartResult> parts = new ArrayList<>();
                        byte[] buf = new byte[PART_SIZE_BYTES];
                        int partNum = 1;
                        try {
                            while (true) {
                                int read = readUpTo(countingIn, buf);
                                if (read <= 0) break;
                                MultipartPartResult part = provider.uploadPart(
                                        credentials, objectKey, uploadId, partNum++,
                                        new ByteArrayInputStream(buf, 0, read), read);
                                requestsUsed++;
                                parts.add(part);
                            }
                            res = provider.completeMultipartUpload(credentials, objectKey, uploadId, parts);
                            requestsUsed++;
                            outcome.recordRequests(writeClass, requestsUsed);
                            outcome.setActualStorageBytes(countingIn.getBytesRead());
                            return res;
                        } catch (Exception ex) {
                            try {
                                provider.abortMultipartUpload(credentials, objectKey, uploadId);
                                RequestClass abortClass = guardedExecutor.classify(connection.getProvider(), OperationType.MULTIPART_ABORT);
                                outcome.recordRequests(abortClass, outcome.getActualRequestCounts().getOrDefault(abortClass, 0L) + 1L);
                            } catch (Exception ignored) {}
                            outcome.recordRequests(writeClass, requestsUsed);
                            throw ex;
                        }
                    }
                }
        );

        FileEntity entity = fileRepository.findByStorageConnectionIdAndObjectKey(connection.getId(), objectKey)
                .orElseGet(FileEntity::new);
        entity.setUserId(userId);
        entity.setStorageConnectionId(connection.getId());
        entity.setFolderId(folderId);
        entity.setObjectKey(objectKey);
        entity.setFileName(safeName);
        entity.setContentType(contentType);
        entity.setFileSize(uploadResult.bytesUploaded());
        entity.setChecksum(uploadResult.eTag());
        entity.setTrashed(false);
        entity.setTrashedAt(null);
        entity.setLastModified(Instant.now());
        fileRepository.save(entity);

        return toDto(entity, connection.getProvider(), connection.getConnectionName());
    }

    public ResponseEntity<InputStreamResource> downloadOrStream(UUID userId,
                                                                UUID fileId,
                                                                String rangeHeader,
                                                                boolean inline) {
        FileEntity file = requireOwnedFile(userId, fileId);
        StorageConnectionEntity connection = connectionService.requireOwnedConnection(userId, file.getStorageConnectionId());
        ProviderCredentials credentials = connectionService.decryptCredentials(connection);

        Long rangeStart = null;
        Long rangeEnd = null;
        long expectedTransferBytes = Math.max(1L, file.getFileSize());

        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            long[] parsed = parseRangeHeader(rangeHeader, file.getFileSize());
            rangeStart = parsed[0];
            rangeEnd = parsed[1];
            expectedTransferBytes = (rangeEnd - rangeStart) + 1L;
        }

        final Long fStart = rangeStart;
        final Long fEnd = rangeEnd;
        final long fExpected = expectedTransferBytes;
        OperationType opType = rangeStart != null
                ? OperationType.RANGE_STREAM
                : (inline ? OperationType.PREVIEW_OBJECT : OperationType.DOWNLOAD_OBJECT);

        DownloadedObject downloaded = guardedExecutor.execute(
                userId,
                connection.getId(),
                credentials,
                opType,
                "dl-" + UUID.randomUUID(),
                0L,
                fExpected,
                null,
                (provider, ticket, outcome) -> {
                    DownloadedObject obj = provider.getObjectStream(credentials, file.getObjectKey(), fStart, fEnd);
                    outcome.setActualBandwidthBytes(obj.contentLength() > 0 ? obj.contentLength() : fExpected);
                    return obj;
                }
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(file.getContentType()));
        headers.setContentLength(downloaded.contentLength());
        headers.set(HttpHeaders.ACCEPT_RANGES, "bytes");
        String dispositionType = inline ? "inline" : "attachment";
        headers.set(HttpHeaders.CONTENT_DISPOSITION, dispositionType + "; filename=\"" + file.getFileName().replace("\"", "") + "\"");

        if (downloaded.partialContent()) {
            headers.set(HttpHeaders.CONTENT_RANGE,
                    "bytes " + downloaded.rangeStart() + "-" + downloaded.rangeEnd() + "/" + file.getFileSize());
            return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                    .headers(headers)
                    .body(new InputStreamResource(downloaded.inputStream()));
        }

        return ResponseEntity.ok()
                .headers(headers)
                .body(new InputStreamResource(downloaded.inputStream()));
    }

    public PresignedPreviewDto generatePreviewUrl(UUID userId, UUID fileId) {
        FileEntity file = requireOwnedFile(userId, fileId);
        StorageConnectionEntity connection = connectionService.requireOwnedConnection(userId, file.getStorageConnectionId());
        ProviderCredentials credentials = connectionService.decryptCredentials(connection);
        long ttlSeconds = properties.costProtection().defaultPresignedUrlTtlSeconds();

        URL url = guardedExecutor.execute(
                userId,
                connection.getId(),
                credentials,
                OperationType.PREVIEW_OBJECT,
                "preview-url-" + UUID.randomUUID(),
                0L,
                Math.max(1L, file.getFileSize()),
                null,
                (provider, ticket, outcome) -> {
                    outcome.setActualBandwidthBytes(file.getFileSize());
                    return provider.generatePresignedDownloadUrl(credentials, file.getObjectKey(), Duration.ofSeconds(ttlSeconds));
                }
        );
        return new PresignedPreviewDto(url.toString(), ttlSeconds, file.getContentType(), file.getFileName());
    }

    @Transactional
    public FileDto renameFile(UUID userId, UUID fileId, String newFileName) {
        FileEntity file = requireOwnedFile(userId, fileId);
        String cleanName = sanitizeFileName(newFileName);
        if (cleanName.equals(file.getFileName())) {
            StorageConnectionEntity c = connectionService.requireOwnedConnection(userId, file.getStorageConnectionId());
            return toDto(file, c.getProvider(), c.getConnectionName());
        }

        StorageConnectionEntity connection = connectionService.requireOwnedConnection(userId, file.getStorageConnectionId());
        ProviderCredentials credentials = connectionService.decryptCredentials(connection);

        String prefix = "";
        int lastSlash = file.getObjectKey().lastIndexOf('/');
        if (lastSlash >= 0) {
            prefix = file.getObjectKey().substring(0, lastSlash + 1);
        }
        String destKey = prefix + cleanName;

        Map<RequestClass, Long> reqs = new EnumMap<>(RequestClass.class);
        reqs.merge(guardedExecutor.classify(connection.getProvider(), OperationType.COPY_OBJECT), 1L, Long::sum);
        reqs.merge(guardedExecutor.classify(connection.getProvider(), OperationType.HEAD_OBJECT), 1L, Long::sum);
        reqs.merge(guardedExecutor.classify(connection.getProvider(), OperationType.DELETE_OBJECT), 1L, Long::sum);

        String newETag = guardedExecutor.execute(
                userId,
                connection.getId(),
                credentials,
                OperationType.RENAME_OBJECT,
                "rename-" + UUID.randomUUID(),
                file.getFileSize(),
                0L,
                reqs,
                (provider, ticket, outcome) -> {
                    var copyRes = provider.copyObjectSameProvider(credentials, file.getObjectKey(), destKey);
                    var headRes = provider.headObject(credentials, destKey);
                    if (headRes.contentLength() != file.getFileSize()) {
                        throw new IllegalStateException("Destination integrity check failed during rename; source preserved.");
                    }
                    provider.deleteObject(credentials, file.getObjectKey());
                    // Source was deleted after verification, net storage delta = 0
                    outcome.setActualStorageBytes(0L);
                    return copyRes.eTag();
                }
        );

        file.setObjectKey(destKey);
        file.setFileName(cleanName);
        file.setChecksum(newETag);
        file.setLastModified(Instant.now());
        fileRepository.save(file);
        return toDto(file, connection.getProvider(), connection.getConnectionName());
    }

    @Transactional
    public Object copyOrMoveFile(UUID userId, UUID fileId, CopyMoveRequest request, TransferType type) {
        FileEntity file = requireOwnedFile(userId, fileId);
        if (!file.getStorageConnectionId().equals(request.destinationConnectionId())) {
            return transferService.executeTransfer(userId, new CreateTransferRequest(
                    fileId, request.destinationConnectionId(), request.destinationFolderId(), type
            ));
        }

        StorageConnectionEntity connection = connectionService.requireOwnedConnection(userId, file.getStorageConnectionId());
        ProviderCredentials credentials = connectionService.decryptCredentials(connection);
        String destPrefix = "";
        if (request.destinationFolderId() != null) {
            FolderEntity folder = folderService.requireOwnedFolder(userId, request.destinationFolderId());
            if (!folder.getStorageConnectionId().equals(connection.getId())) {
                throw new BadRequestException("Destination folder does not belong to target connection.");
            }
            destPrefix = folder.getPrefixPath();
        }
        String destKey = destPrefix + file.getFileName();
        if (destKey.equals(file.getObjectKey())) {
            if (type == TransferType.MOVE) {
                return toDto(file, connection.getProvider(), connection.getConnectionName());
            }
            destKey = destPrefix + "copy-" + file.getFileName();
        }

        final String finalDestKey = destKey;
        Map<RequestClass, Long> reqs = new EnumMap<>(RequestClass.class);
        reqs.merge(guardedExecutor.classify(connection.getProvider(), OperationType.COPY_OBJECT), 1L, Long::sum);
        reqs.merge(guardedExecutor.classify(connection.getProvider(), OperationType.HEAD_OBJECT), 1L, Long::sum);
        if (type == TransferType.MOVE) {
            reqs.merge(guardedExecutor.classify(connection.getProvider(), OperationType.DELETE_OBJECT), 1L, Long::sum);
        }

        String eTag = guardedExecutor.execute(
                userId,
                connection.getId(),
                credentials,
                type == TransferType.COPY ? OperationType.COPY_OBJECT : OperationType.RENAME_OBJECT,
                "copymove-" + UUID.randomUUID(),
                file.getFileSize(),
                0L,
                reqs,
                (provider, ticket, outcome) -> {
                    var copyRes = provider.copyObjectSameProvider(credentials, file.getObjectKey(), finalDestKey);
                    var headRes = provider.headObject(credentials, finalDestKey);
                    if (headRes.contentLength() != file.getFileSize()) {
                        throw new IllegalStateException("Copy verification failed; source untouched.");
                    }
                    if (type == TransferType.MOVE) {
                        provider.deleteObject(credentials, file.getObjectKey());
                        outcome.setActualStorageBytes(0L);
                    } else {
                        outcome.setActualStorageBytes(file.getFileSize());
                    }
                    return copyRes.eTag();
                }
        );

        if (type == TransferType.MOVE) {
            file.setFolderId(request.destinationFolderId());
            file.setObjectKey(finalDestKey);
            file.setChecksum(eTag);
            file.setLastModified(Instant.now());
            fileRepository.save(file);
            return toDto(file, connection.getProvider(), connection.getConnectionName());
        }

        FileEntity copy = new FileEntity();
        copy.setUserId(userId);
        copy.setStorageConnectionId(connection.getId());
        copy.setFolderId(request.destinationFolderId());
        copy.setObjectKey(finalDestKey);
        copy.setFileName(finalDestKey.substring(finalDestKey.lastIndexOf('/') + 1));
        copy.setContentType(file.getContentType());
        copy.setFileSize(file.getFileSize());
        copy.setChecksum(eTag);
        copy.setLastModified(Instant.now());
        fileRepository.save(copy);
        return toDto(copy, connection.getProvider(), connection.getConnectionName());
    }

    @Transactional
    public FileDto setStarred(UUID userId, UUID fileId, boolean starred) {
        FileEntity file = requireOwnedFile(userId, fileId);
        file.setStarred(starred);
        fileRepository.save(file);
        StorageConnectionEntity conn = connectionService.requireOwnedConnection(userId, file.getStorageConnectionId());
        return toDto(file, conn.getProvider(), conn.getConnectionName());
    }

    @Transactional
    public FileDto setTrashed(UUID userId, UUID fileId, boolean trashed) {
        FileEntity file = requireOwnedFile(userId, fileId);
        file.setTrashed(trashed);
        file.setTrashedAt(trashed ? Instant.now() : null);
        fileRepository.save(file);
        StorageConnectionEntity conn = connectionService.requireOwnedConnection(userId, file.getStorageConnectionId());
        return toDto(file, conn.getProvider(), conn.getConnectionName());
    }

    @Transactional
    public void deleteFile(UUID userId, UUID fileId, boolean permanent) {
        FileEntity file = requireOwnedFile(userId, fileId);
        if (!permanent) {
            file.setTrashed(true);
            file.setTrashedAt(Instant.now());
            fileRepository.save(file);
            return;
        }
        StorageConnectionEntity connection = connectionService.requireOwnedConnection(userId, file.getStorageConnectionId());
        ProviderCredentials credentials = connectionService.decryptCredentials(connection);
        guardedExecutor.execute(
                userId,
                connection.getId(),
                credentials,
                OperationType.DELETE_OBJECT,
                "del-" + UUID.randomUUID(),
                0L,
                0L,
                null,
                (provider, ticket, outcome) -> {
                    provider.deleteObject(credentials, file.getObjectKey());
                    return null;
                }
        );
        long freed = file.getFileSize();
        fileRepository.delete(file);
        costProtectionService.recordStorageFreed(userId, connection.getId(), freed);
    }

    @Transactional
    public void bulkDelete(UUID userId, List<UUID> fileIds, boolean permanent) {
        if (fileIds == null || fileIds.isEmpty()) {
            return;
        }
        for (UUID id : fileIds) {
            deleteFile(userId, id, permanent);
        }
    }

    public FileEntity requireOwnedFile(UUID userId, UUID fileId) {
        return fileRepository.findByIdAndUserId(fileId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("File not found."));
    }

    private int readUpTo(InputStream in, byte[] buf) throws Exception {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n == -1) break;
            off += n;
        }
        return off;
    }

    private long[] parseRangeHeader(String rangeHeader, long fileSize) {
        if (fileSize <= 0) {
            throw new BadRequestException("Cannot serve byte range on empty file.");
        }
        String spec = rangeHeader.substring("bytes=".length()).trim();
        int comma = spec.indexOf(',');
        if (comma >= 0) spec = spec.substring(0, comma);
        String[] parts = spec.split("-", -1);
        if (parts.length != 2) {
            throw new BadRequestException("Invalid Range header.");
        }
        long start = parts[0].isBlank() ? 0L : Long.parseLong(parts[0].trim());
        long end = parts[1].isBlank() ? Math.min(fileSize - 1, start + (4L * 1024L * 1024L) - 1) : Long.parseLong(parts[1].trim());
        if (start < 0 || end < start || start >= fileSize) {
            throw new BadRequestException("Requested range not satisfiable.");
        }
        end = Math.min(end, fileSize - 1);
        return new long[]{start, end};
    }

    public String sanitizeFileName(String original) {
        if (original == null || original.isBlank()) {
            throw new BadRequestException("Filename cannot be empty.");
        }
        String cleaned = original.replace('\\', '/');
        int idx = cleaned.lastIndexOf('/');
        if (idx >= 0) {
            cleaned = cleaned.substring(idx + 1);
        }
        cleaned = cleaned.trim();
        if (cleaned.isEmpty() || cleaned.equals(".") || cleaned.equals("..") || cleaned.contains("..") || cleaned.indexOf('\0') >= 0) {
            throw new BadRequestException("Invalid filename.");
        }
        int dot = cleaned.lastIndexOf('.');
        if (dot >= 0 && dot < cleaned.length() - 1) {
            String ext = cleaned.substring(dot + 1).toLowerCase(Locale.ROOT);
            if (BLOCKED_EXTENSIONS.contains(ext)) {
                throw new BadRequestException("File type ." + ext + " is blocked for security.");
            }
        }
        return cleaned;
    }

    private String normalizeContentType(String raw, String fileName) {
        if (raw != null && !raw.isBlank() && raw.contains("/") && !raw.equalsIgnoreCase("application/octet-stream")) {
            return raw;
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".pdf")) return "application/pdf";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".webm")) return "video/webm";
        if (lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".csv")) return "text/plain";
        return "application/octet-stream";
    }

    private FileDto toDto(FileEntity f, ProviderType provider, String connectionName) {
        return new FileDto(
                f.getId(),
                f.getStorageConnectionId(),
                connectionName,
                provider,
                f.getFolderId(),
                f.getObjectKey(),
                f.getFileName(),
                f.getContentType(),
                f.getFileSize(),
                f.getChecksum(),
                f.isStarred(),
                f.isTrashed(),
                f.getLastModified(),
                f.getCreatedAt()
        );
    }

    public record RenameFileRequest(@NotBlank @Size(max = 255) String fileName) {}

    public record CopyMoveRequest(@NotNull UUID destinationConnectionId, UUID destinationFolderId) {}

    public record BulkDeleteRequest(@NotNull List<UUID> fileIds, boolean permanent) {}

    public record StarRequest(boolean starred) {}

    public record PresignedPreviewDto(String url, long expiresInSeconds, String contentType, String fileName) {}

    public record FileDto(
            UUID id,
            UUID storageConnectionId,
            String connectionName,
            ProviderType provider,
            UUID folderId,
            String objectKey,
            String fileName,
            String contentType,
            long fileSize,
            String checksum,
            boolean starred,
            boolean trashed,
            Instant lastModified,
            Instant createdAt
    ) {}
}
