package com.cloudvault.domain.repository;

import com.cloudvault.domain.entity.FileTransferEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FileTransferRepository extends JpaRepository<FileTransferEntity, UUID> {
    List<FileTransferEntity> findAllByUserIdOrderByCreatedAtDesc(UUID userId);
    Optional<FileTransferEntity> findByIdAndUserId(UUID id, UUID userId);
}
