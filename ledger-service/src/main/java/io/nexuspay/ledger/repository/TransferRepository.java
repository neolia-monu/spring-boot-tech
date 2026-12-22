package io.nexuspay.ledger.repository;

import io.nexuspay.ledger.domain.TransferEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface TransferRepository extends JpaRepository<TransferEntity, UUID> {
}
