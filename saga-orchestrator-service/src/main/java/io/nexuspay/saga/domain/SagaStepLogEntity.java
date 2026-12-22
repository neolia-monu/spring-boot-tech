package io.nexuspay.saga.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "saga_step_logs")
public class SagaStepLogEntity {

    @Id
    private UUID id;

    @Column(name = "saga_id", nullable = false)
    private UUID sagaId;

    @Column(name = "step_name", nullable = false, length = 64)
    private String stepName;

    @Column(name = "step_type", nullable = false, length = 20)
    private String stepType;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "external_reference", length = 128)
    private String externalReference;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Column(length = 1000)
    private String detail;

    @Column(name = "correlation_id", length = 128)
    private String correlationId;

    @Column(name = "trace_parent", length = 256)
    private String traceParent;

    @Column(name = "executed_at", nullable = false)
    private Instant executedAt;

    protected SagaStepLogEntity() {
    }

    public SagaStepLogEntity(
            UUID id,
            UUID sagaId,
            String stepName,
            String stepType,
            String status,
            String externalReference,
            String idempotencyKey,
            String detail,
            String correlationId,
            String traceParent,
            Instant executedAt
    ) {
        this.id = id;
        this.sagaId = sagaId;
        this.stepName = stepName;
        this.stepType = stepType;
        this.status = status;
        this.externalReference = externalReference;
        this.idempotencyKey = idempotencyKey;
        this.detail = detail == null || detail.length() <= 1000 ? detail : detail.substring(0, 1000);
        this.correlationId = correlationId;
        this.traceParent = traceParent;
        this.executedAt = executedAt;
    }

    public UUID getId() { return id; }
    public UUID getSagaId() { return sagaId; }
    public String getStepName() { return stepName; }
    public String getStepType() { return stepType; }
    public String getStatus() { return status; }
    public String getExternalReference() { return externalReference; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getDetail() { return detail; }
    public String getCorrelationId() { return correlationId; }
    public String getTraceParent() { return traceParent; }
    public Instant getExecutedAt() { return executedAt; }
}
