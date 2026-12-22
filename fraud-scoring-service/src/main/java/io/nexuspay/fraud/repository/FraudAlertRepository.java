package io.nexuspay.fraud.repository;

import io.nexuspay.fraud.domain.FraudAlertEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface FraudAlertRepository extends JpaRepository<FraudAlertEntity, UUID> {

    List<FraudAlertEntity> findAllByOrderByCreatedAtDesc();

    List<FraudAlertEntity> findByFinalScoreGreaterThanEqualOrderByCreatedAtDesc(int minScore);
}
