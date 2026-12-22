package io.nexuspay.saga.api;

import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.saga.api.dto.CrossBorderSagaRequest;
import io.nexuspay.saga.api.dto.CrossBorderSagaResponse;
import io.nexuspay.saga.service.CrossBorderSagaOrchestrator;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/sagas")
public class SagaController {

    private final CrossBorderSagaOrchestrator orchestrator;

    public SagaController(CrossBorderSagaOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    @PostMapping("/cross-border")
    public ResponseEntity<CrossBorderSagaResponse> startCrossBorder(
            @Valid @RequestBody CrossBorderSagaRequest request,
            @RequestHeader(value = CorrelationHeaders.IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @RequestHeader(value = CorrelationHeaders.CORRELATION_ID, required = false) String correlationId,
            @RequestHeader(value = CorrelationHeaders.TRACEPARENT, required = false) String traceParent
    ) {
        CrossBorderSagaResponse response = orchestrator.startCrossBorderSaga(request, idempotencyKey, correlationId, traceParent);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{id}")
    public CrossBorderSagaResponse getSaga(@PathVariable UUID id) {
        return orchestrator.getSaga(id);
    }

    @GetMapping
    public List<CrossBorderSagaResponse> listSagas() {
        return orchestrator.listSagas();
    }

    @PostMapping("/{id}/recover")
    public CrossBorderSagaResponse recoverSaga(@PathVariable UUID id) {
        return orchestrator.recoverSaga(id);
    }
}
