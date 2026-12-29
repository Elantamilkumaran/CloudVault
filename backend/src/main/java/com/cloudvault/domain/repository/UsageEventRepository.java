package com.cloudvault.domain.repository;

import com.cloudvault.domain.entity.UsageEventEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface UsageEventRepository extends JpaRepository<UsageEventEntity, UUID> {
    List<UsageEventEntity> findAllByUserIdOrderByTimestampDesc(UUID userId, Pageable pageable);
    List<UsageEventEntity> findAllByUserIdAndStorageConnectionIdOrderByTimestampDesc(
            UUID userId, UUID storageConnectionId, Pageable pageable);
}
