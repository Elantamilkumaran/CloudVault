package com.cloudvault.domain.repository;

import com.cloudvault.domain.entity.FolderEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FolderRepository extends JpaRepository<FolderEntity, UUID> {
    List<FolderEntity> findAllByUserIdAndTrashedOrderByFolderNameAsc(UUID userId, boolean trashed);
    List<FolderEntity> findAllByUserIdAndStorageConnectionIdAndParentFolderIdAndTrashedOrderByFolderNameAsc(
            UUID userId, UUID storageConnectionId, UUID parentFolderId, boolean trashed);
    List<FolderEntity> findAllByUserIdAndParentFolderIdAndTrashedOrderByFolderNameAsc(
            UUID userId, UUID parentFolderId, boolean trashed);
    Optional<FolderEntity> findByIdAndUserId(UUID id, UUID userId);
    List<FolderEntity> findAllByUserIdAndStorageConnectionIdAndPrefixPathStartingWith(
            UUID userId, UUID storageConnectionId, String prefixPath);
}
