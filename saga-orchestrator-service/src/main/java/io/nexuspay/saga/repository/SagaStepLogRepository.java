package io.nexuspay.saga.repository;

import io.nexuspay.saga.domain.SagaStepLogEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SagaStepLogRepository extends JpaRepository<SagaStepLogEntity, UUID> {
    List<SagaStepLogEntity> findBySagaIdOrderByExecutedAtAsc(UUID sagaId);
}
