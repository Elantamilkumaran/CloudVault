package com.cloudvault.domain.repository;

import com.cloudvault.domain.entity.BudgetReservationEntity;
import com.cloudvault.domain.enums.ReservationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface BudgetReservationRepository extends JpaRepository<BudgetReservationEntity, UUID> {

    List<BudgetReservationEntity> findAllByIdempotencyKeyAndStorageConnectionId(String idempotencyKey, UUID storageConnectionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from BudgetReservationEntity r where r.operationId = :operationId order by r.resourceType asc, r.requestClass asc")
    List<BudgetReservationEntity> findAllByOperationIdForUpdate(@Param("operationId") String operationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from BudgetReservationEntity r where r.reservationStatus = :status and r.expiresAt < :now")
    List<BudgetReservationEntity> findExpiredForUpdate(
            @Param("status") ReservationStatus status,
            @Param("now") Instant now);
}
