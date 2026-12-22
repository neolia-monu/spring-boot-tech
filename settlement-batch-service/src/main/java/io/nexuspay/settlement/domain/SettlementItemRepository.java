package io.nexuspay.settlement.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface SettlementItemRepository extends JpaRepository<SettlementItem, UUID> {
}
