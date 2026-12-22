package io.nexuspay.query.repository;

import io.nexuspay.query.domain.AccountProjectionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AccountProjectionRepository extends JpaRepository<AccountProjectionEntity, UUID> {
}
