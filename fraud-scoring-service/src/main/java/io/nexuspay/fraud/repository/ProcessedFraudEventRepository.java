package io.nexuspay.fraud.repository;

import io.nexuspay.fraud.domain.ProcessedFraudEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.UUID;

public interface ProcessedFraudEventRepository extends JpaRepository<ProcessedFraudEventEntity, UUID> {

    long countBySourceAccountIdAndProcessedAtAfter(UUID sourceAccountId, Instant since);

    boolean existsBySourceAccountIdAndDestinationAccountIdAndProcessedAtAfter(
            UUID sourceAccountId,
            UUID destinationAccountId,
            Instant since
    );
}
