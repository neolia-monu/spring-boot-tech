package io.nexuspay.saga.repository;

import io.nexuspay.saga.domain.SagaIdempotencyKeyEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SagaIdempotencyKeyRepository extends JpaRepository<SagaIdempotencyKeyEntity, String> {
}
