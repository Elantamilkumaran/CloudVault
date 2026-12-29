package com.cloudvault.domain.repository;

import com.cloudvault.domain.entity.FileEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FileRepository extends JpaRepository<FileEntity, UUID> {
    Optional<FileEntity> findByIdAndUserId(UUID id, UUID userId);
    Optional<FileEntity> findByStorageConnectionIdAndObjectKey(UUID storageConnectionId, String objectKey);
    List<FileEntity> findAllByUserIdAndTrashedOrderByLastModifiedDesc(UUID userId, boolean trashed);
    List<FileEntity> findAllByUserIdAndStarredAndTrashedOrderByLastModifiedDesc(UUID userId, boolean starred, boolean trashed);
    List<FileEntity> findAllByUserIdAndStorageConnectionIdAndFolderIdAndTrashedOrderByFileNameAsc(
            UUID userId, UUID storageConnectionId, UUID folderId, boolean trashed);
    List<FileEntity> findAllByUserIdAndFolderIdAndTrashedOrderByFileNameAsc(
            UUID userId, UUID folderId, boolean trashed);
    List<FileEntity> findAllByUserIdAndStorageConnectionIdAndTrashed(UUID userId, UUID storageConnectionId, boolean trashed);
    List<FileEntity> findAllByUserIdAndStorageConnectionIdAndObjectKeyStartingWith(
            UUID userId, UUID storageConnectionId, String prefix);
}
