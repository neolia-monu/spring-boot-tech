package io.nexuspay.query.repository;

import io.nexuspay.query.domain.TransferHistoryProjectionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TransferHistoryProjectionRepository extends JpaRepository<TransferHistoryProjectionEntity, UUID> {
    List<TransferHistoryProjectionEntity> findByAccountIdOrderByOccurredAtDesc(UUID accountId);

    List<TransferHistoryProjectionEntity> findByTransferId(UUID transferId);
}
