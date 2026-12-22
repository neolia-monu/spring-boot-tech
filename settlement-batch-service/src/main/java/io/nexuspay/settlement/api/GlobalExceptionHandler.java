package io.nexuspay.settlement.api;

import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.common.error.ApiProblemFactory;
import io.nexuspay.common.error.NexusPayException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(NexusPayException.class)
    public ResponseEntity<ProblemDetail> handleNexusPayException(NexusPayException ex, HttpServletRequest request) {
        String correlationId = request.getHeader(CorrelationHeaders.CORRELATION_ID);
        ProblemDetail problem = ApiProblemFactory.fromException(ex, URI.create(request.getRequestURI()), correlationId);
        return ResponseEntity.status(ex.getStatus()).body(problem);
    }
}
