package com.cloudvault.folder;

import com.cloudvault.common.exception.BadRequestException;
import com.cloudvault.common.exception.ResourceNotFoundException;
import com.cloudvault.connection.StorageConnectionService;
import com.cloudvault.cost.GuardedStorageExecutor;
import com.cloudvault.domain.entity.FolderEntity;
import com.cloudvault.domain.entity.StorageConnectionEntity;
import com.cloudvault.domain.enums.OperationType;
import com.cloudvault.domain.repository.FileRepository;
import com.cloudvault.domain.repository.FolderRepository;
import com.cloudvault.storage.provider.ProviderCredentials;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Service
public class FolderService {

    private final FolderRepository folderRepository;
    private final FileRepository fileRepository;
    private final StorageConnectionService connectionService;
    private final GuardedStorageExecutor guardedExecutor;

    public FolderService(FolderRepository folderRepository,
                         FileRepository fileRepository,
                         StorageConnectionService connectionService,
                         GuardedStorageExecutor guardedExecutor) {
        this.folderRepository = folderRepository;
        this.fileRepository = fileRepository;
        this.connectionService = connectionService;
        this.guardedExecutor = guardedExecutor;
    }

    @Transactional(readOnly = true)
    public List<FolderDto> listFolders(UUID userId, UUID connectionId, UUID parentFolderId, boolean trashed) {
        List<FolderEntity> entities;
        if (trashed) {
            entities = folderRepository.findAllByUserIdAndTrashedOrderByFolderNameAsc(userId, true);
        } else if (connectionId != null) {
            entities = folderRepository.findAllByUserIdAndStorageConnectionIdAndParentFolderIdAndTrashedOrderByFolderNameAsc(
                    userId, connectionId, parentFolderId, false);
        } else {
            entities = folderRepository.findAllByUserIdAndParentFolderIdAndTrashedOrderByFolderNameAsc(
                    userId, parentFolderId, false);
        }
        return entities.stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public FolderEntity requireOwnedFolder(UUID userId, UUID folderId) {
        return folderRepository.findByIdAndUserId(folderId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Folder not found."));
    }

    @Transactional(readOnly = true)
    public List<FolderDto> getBreadcrumbs(UUID userId, UUID folderId) {
        List<FolderDto> chain = new ArrayList<>();
        UUID current = folderId;
        int guard = 0;
        while (current != null && guard++ < 50) {
            FolderEntity folder = requireOwnedFolder(userId, current);
            chain.add(toDto(folder));
            current = folder.getParentFolderId();
        }
        Collections.reverse(chain);
        return chain;
    }

    @Transactional
    public FolderDto createFolder(UUID userId, CreateFolderRequest request) {
        String cleanName = sanitizeFolderName(request.folderName());
        StorageConnectionEntity connection = connectionService.requireOwnedConnection(userId, request.connectionId());

        String parentPrefix = "";
        if (request.parentFolderId() != null) {
            FolderEntity parent = requireOwnedFolder(userId, request.parentFolderId());
            if (!parent.getStorageConnectionId().equals(connection.getId())) {
                throw new BadRequestException("Parent folder belongs to a different storage connection.");
            }
            parentPrefix = parent.getPrefixPath();
        }
        String prefixPath = parentPrefix + cleanName + "/";
        ProviderCredentials credentials = connectionService.decryptCredentials(connection);

        // Create zero-byte folder marker on provider under strict cost protection
        guardedExecutor.execute(
                userId,
                connection.getId(),
                credentials,
                OperationType.CREATE_FOLDER_MARKER,
                "mkdir-" + UUID.randomUUID(),
                0L,
                0L,
                null,
                (provider, ticket, outcome) -> provider.putObject(
                        credentials, prefixPath, new ByteArrayInputStream(new byte[0]), 0L, "application/x-directory")
        );

        FolderEntity entity = new FolderEntity();
        entity.setUserId(userId);
        entity.setStorageConnectionId(connection.getId());
        entity.setParentFolderId(request.parentFolderId());
        entity.setFolderName(cleanName);
        entity.setPrefixPath(prefixPath);
        folderRepository.save(entity);
        return toDto(entity);
    }

    @Transactional
    public FolderDto renameFolder(UUID userId, UUID folderId, RenameFolderRequest request) {
        FolderEntity folder = requireOwnedFolder(userId, folderId);
        String cleanName = sanitizeFolderName(request.folderName());

        String parentPrefix = "";
        if (folder.getParentFolderId() != null) {
            parentPrefix = requireOwnedFolder(userId, folder.getParentFolderId()).getPrefixPath();
        }
        String oldPrefix = folder.getPrefixPath();
        String newPrefix = parentPrefix + cleanName + "/";

        folder.setFolderName(cleanName);
        folder.setPrefixPath(newPrefix);
        folderRepository.save(folder);

        // Update descendant subfolder prefixes cleanly
        List<FolderEntity> descendants = folderRepository
                .findAllByUserIdAndStorageConnectionIdAndPrefixPathStartingWith(userId, folder.getStorageConnectionId(), oldPrefix);
        for (FolderEntity desc : descendants) {
            if (!desc.getId().equals(folder.getId())) {
                desc.setPrefixPath(newPrefix + desc.getPrefixPath().substring(oldPrefix.length()));
                folderRepository.save(desc);
            }
        }
        return toDto(folder);
    }

    @Transactional
    public void deleteFolder(UUID userId, UUID folderId, boolean permanent) {
        FolderEntity folder = requireOwnedFolder(userId, folderId);
        if (!permanent) {
            folder.setTrashed(true);
            folder.setTrashedAt(Instant.now());
            folderRepository.save(folder);
            var files = fileRepository.findAllByUserIdAndStorageConnectionIdAndObjectKeyStartingWith(
                    userId, folder.getStorageConnectionId(), folder.getPrefixPath());
            for (var f : files) {
                f.setTrashed(true);
                f.setTrashedAt(Instant.now());
                fileRepository.save(f);
            }
            return;
        }

        StorageConnectionEntity connection = connectionService.requireOwnedConnection(userId, folder.getStorageConnectionId());
        ProviderCredentials credentials = connectionService.decryptCredentials(connection);

        // Delete marker if present via guarded executor
        guardedExecutor.execute(
                userId,
                connection.getId(),
                credentials,
                OperationType.DELETE_OBJECT,
                "rmdir-" + UUID.randomUUID(),
                0L,
                0L,
                null,
                (provider, ticket, outcome) -> {
                    provider.deleteObject(credentials, folder.getPrefixPath());
                    return null;
                }
        );
        folderRepository.delete(folder);
    }

    @Transactional
    public FolderDto restoreFolder(UUID userId, UUID folderId) {
        FolderEntity folder = requireOwnedFolder(userId, folderId);
        folder.setTrashed(false);
        folder.setTrashedAt(null);
        folderRepository.save(folder);
        return toDto(folder);
    }

    public String sanitizeFolderName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BadRequestException("Folder name cannot be empty.");
        }
        String trimmed = raw.trim();
        if (trimmed.contains("/") || trimmed.contains("\\") || trimmed.contains("..") || trimmed.indexOf('\0') >= 0) {
            throw new BadRequestException("Folder name contains invalid path characters.");
        }
        return trimmed;
    }

    public FolderDto toDto(FolderEntity e) {
        return new FolderDto(
                e.getId(),
                e.getStorageConnectionId(),
                e.getParentFolderId(),
                e.getFolderName(),
                e.getPrefixPath(),
                e.isTrashed(),
                e.getCreatedAt(),
                e.getUpdatedAt()
        );
    }

    public record CreateFolderRequest(
            @NotNull UUID connectionId,
            UUID parentFolderId,
            @NotBlank @Size(max = 255) String folderName
    ) {}

    public record RenameFolderRequest(
            @NotBlank @Size(max = 255) String folderName
    ) {}

    public record FolderDto(
            UUID id,
            UUID storageConnectionId,
            UUID parentFolderId,
            String folderName,
            String prefixPath,
            boolean trashed,
            Instant createdAt,
            Instant updatedAt
    ) {}
}
