package io.nexuspay.ledger.api;

import io.nexuspay.common.error.ApiProblemFactory;
import io.nexuspay.common.error.NexusPayException;
import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(NexusPayException.class)
    public ResponseEntity<ProblemDetail> handleNexusPay(NexusPayException ex, HttpServletRequest request) {
        ProblemDetail problem = ApiProblemFactory.fromException(ex, URI.create(request.getRequestURI()), correlationId());
        return ResponseEntity.status(ex.getStatus()).body(problem);
    }

    @ExceptionHandler({ObjectOptimisticLockingFailureException.class, OptimisticLockException.class})
    public ResponseEntity<ProblemDetail> handleOptimisticLock(Exception ex, HttpServletRequest request) {
        ProblemDetail problem = ApiProblemFactory.of(
                HttpStatus.CONFLICT,
                "optimistic-lock-conflict",
                HttpStatus.CONFLICT.getReasonPhrase(),
                "Concurrent modification detected on account; retry transfer with the same X-Idempotency-Key",
                URI.create(request.getRequestURI()),
                correlationId()
        );
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleDataIntegrity(DataIntegrityViolationException ex, HttpServletRequest request) {
        ProblemDetail problem = ApiProblemFactory.conflict(
                "Request violated a ledger integrity constraint",
                URI.create(request.getRequestURI()),
                correlationId()
        );
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler({IllegalArgumentException.class, MissingRequestHeaderException.class})
    public ResponseEntity<ProblemDetail> handleBadRequest(Exception ex, HttpServletRequest request) {
        ProblemDetail problem = ApiProblemFactory.badRequest(
                ex.getMessage(),
                URI.create(request.getRequestURI()),
                correlationId()
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(problem);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .findFirst()
                .orElse("Validation failed");
        ProblemDetail problem = ApiProblemFactory.badRequest(
                message,
                URI.create(request.getRequestURI()),
                correlationId()
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(problem);
    }

    private String correlationId() {
        return MDC.get("correlationId");
    }
}
