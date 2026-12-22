package io.nexuspay.ledger.repository;

import io.nexuspay.common.event.OutboxEvent;
import io.nexuspay.ledger.domain.OutboxEventEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, UUID> {
    List<OutboxEventEntity> findByStatusOrderByOccurredAtAsc(OutboxEvent.OutboxStatus status, Pageable pageable);
}
