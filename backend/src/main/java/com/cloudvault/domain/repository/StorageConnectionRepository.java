package com.cloudvault.domain.repository;

import com.cloudvault.domain.entity.StorageConnectionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StorageConnectionRepository extends JpaRepository<StorageConnectionEntity, UUID> {
    List<StorageConnectionEntity> findAllByUserIdOrderByCreatedAtDesc(UUID userId);
    Optional<StorageConnectionEntity> findByIdAndUserId(UUID id, UUID userId);
    boolean existsByUserIdAndConnectionNameIgnoreCase(UUID userId, String connectionName);
}
