package io.nexuspay.settlement.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SettlementBatchRepository extends JpaRepository<SettlementBatch, UUID> {

    Optional<SettlementBatch> findBySettlementDateAndJobExecutionId(LocalDate settlementDate, long jobExecutionId);

    List<SettlementBatch> findBySettlementDateOrderByCreatedAtDesc(LocalDate settlementDate);

    List<SettlementBatch> findAllByOrderByCreatedAtDesc();
}
