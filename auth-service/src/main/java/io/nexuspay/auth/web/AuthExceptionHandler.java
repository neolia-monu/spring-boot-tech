package io.nexuspay.auth.web;

import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.common.error.ApiProblemFactory;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;

@RestControllerAdvice
public class AuthExceptionHandler {

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ProblemDetail> handleAuthentication(AuthenticationException ex, HttpServletRequest request) {
        String correlationId = CorrelationHeaders.resolveOrGenerate(request.getHeader(CorrelationHeaders.CORRELATION_ID));
        ProblemDetail problem = ApiProblemFactory.unauthorized(
                "Invalid credentials",
                URI.create(request.getRequestURI()),
                correlationId
        );
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(CorrelationHeaders.CORRELATION_ID, correlationId)
                .body(problem);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleBadRequest(IllegalArgumentException ex, HttpServletRequest request) {
        String correlationId = CorrelationHeaders.resolveOrGenerate(request.getHeader(CorrelationHeaders.CORRELATION_ID));
        ProblemDetail problem = ApiProblemFactory.badRequest(
                ex.getMessage(),
                URI.create(request.getRequestURI()),
                correlationId
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .header(CorrelationHeaders.CORRELATION_ID, correlationId)
                .body(problem);
    }
}
