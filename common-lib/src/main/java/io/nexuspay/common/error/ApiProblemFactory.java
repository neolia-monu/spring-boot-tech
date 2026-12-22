package io.nexuspay.common.error;

import io.nexuspay.common.api.ApiConstants;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import java.net.URI;
import java.time.Instant;

public final class ApiProblemFactory {

    private ApiProblemFactory() {
    }

    public static ProblemDetail of(
            HttpStatus status,
            String errorCode,
            String title,
            String detail,
            URI instance,
            String correlationId
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(ApiConstants.PROBLEM_BASE_URI + errorCode));
        problem.setTitle(title);
        if (instance != null) {
            problem.setInstance(instance);
        }
        problem.setProperty("errorCode", errorCode);
        problem.setProperty("timestamp", Instant.now().toString());
        if (correlationId != null && !correlationId.isBlank()) {
            problem.setProperty("correlationId", correlationId.trim());
        }
        return problem;
    }

    public static ProblemDetail fromException(NexusPayException ex, URI instance, String correlationId) {
        return of(ex.getStatus(), ex.getErrorCode(), ex.getStatus().getReasonPhrase(), ex.getMessage(), instance, correlationId);
    }

    public static ProblemDetail badRequest(String detail, URI instance, String correlationId) {
        return of(HttpStatus.BAD_REQUEST, "bad-request", HttpStatus.BAD_REQUEST.getReasonPhrase(), detail, instance, correlationId);
    }

    public static ProblemDetail unauthorized(String detail, URI instance, String correlationId) {
        return of(HttpStatus.UNAUTHORIZED, "unauthorized", HttpStatus.UNAUTHORIZED.getReasonPhrase(), detail, instance, correlationId);
    }

    public static ProblemDetail notFound(String detail, URI instance, String correlationId) {
        return of(HttpStatus.NOT_FOUND, "resource-not-found", HttpStatus.NOT_FOUND.getReasonPhrase(), detail, instance, correlationId);
    }

    public static ProblemDetail conflict(String detail, URI instance, String correlationId) {
        return of(HttpStatus.CONFLICT, "conflict", HttpStatus.CONFLICT.getReasonPhrase(), detail, instance, correlationId);
    }

    public static ProblemDetail serviceUnavailable(String detail, URI instance, String correlationId) {
        return of(HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable", HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase(), detail, instance, correlationId);
    }
}
