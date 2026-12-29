package com.cloudvault.domain.repository;

import com.cloudvault.domain.entity.UsageBudgetEntity;
import com.cloudvault.domain.enums.RequestClass;
import com.cloudvault.domain.enums.ResourceType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UsageBudgetRepository extends JpaRepository<UsageBudgetEntity, UUID> {

    List<UsageBudgetEntity> findAllByUserIdOrderByStorageConnectionIdAscResourceTypeAscRequestClassAsc(UUID userId);

    List<UsageBudgetEntity> findAllByUserIdAndStorageConnectionIdOrderByResourceTypeAscRequestClassAsc(
            UUID userId, UUID storageConnectionId);

    Optional<UsageBudgetEntity> findByStorageConnectionIdAndResourceTypeAndRequestClass(
            UUID storageConnectionId, ResourceType resourceType, RequestClass requestClass);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select b from UsageBudgetEntity b
            where b.storageConnectionId = :connectionId and b.userId = :userId
            order by b.resourceType asc, b.requestClass asc
            """)
    List<UsageBudgetEntity> findAllForUpdateByConnectionAndUser(
            @Param("connectionId") UUID connectionId,
            @Param("userId") UUID userId);
}
