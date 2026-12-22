package io.nexuspay.status.api;

import io.nexuspay.common.error.ApiProblemFactory;
import io.nexuspay.common.error.NexusPayException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(NexusPayException.class)
    public ResponseEntity<ProblemDetail> handleNexusPay(NexusPayException ex, HttpServletRequest request) {
        ProblemDetail problem = ApiProblemFactory.fromException(
                ex,
                URI.create(request.getRequestURI()),
                MDC.get("correlationId")
        );
        return ResponseEntity.status(ex.getStatus()).body(problem);
    }
}
