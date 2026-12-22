package io.nexuspay.settlement.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface PendingSettlementTransferRepository extends JpaRepository<PendingSettlementTransfer, UUID> {
}
