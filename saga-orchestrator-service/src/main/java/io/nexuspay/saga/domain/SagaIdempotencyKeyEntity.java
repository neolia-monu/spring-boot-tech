package io.nexuspay.saga.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "saga_idempotency_keys")
public class SagaIdempotencyKeyEntity {

    @Id
    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Column(name = "saga_id", nullable = false)
    private UUID sagaId;

    @Column(name = "request_fingerprint", nullable = false, length = 128)
    private String requestFingerprint;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected SagaIdempotencyKeyEntity() {
    }

    public SagaIdempotencyKeyEntity(String idempotencyKey, UUID sagaId, String requestFingerprint, Instant createdAt) {
        this.idempotencyKey = idempotencyKey;
        this.sagaId = sagaId;
        this.requestFingerprint = requestFingerprint;
        this.createdAt = createdAt;
    }

    public String getIdempotencyKey() { return idempotencyKey; }
    public UUID getSagaId() { return sagaId; }
    public String getRequestFingerprint() { return requestFingerprint; }
    public Instant getCreatedAt() { return createdAt; }
}
