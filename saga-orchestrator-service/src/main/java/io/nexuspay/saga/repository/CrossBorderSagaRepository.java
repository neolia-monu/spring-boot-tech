package io.nexuspay.saga.repository;

import io.nexuspay.saga.domain.CrossBorderSagaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CrossBorderSagaRepository extends JpaRepository<CrossBorderSagaEntity, UUID> {
    List<CrossBorderSagaEntity> findAllByOrderByCreatedAtDesc();
}
