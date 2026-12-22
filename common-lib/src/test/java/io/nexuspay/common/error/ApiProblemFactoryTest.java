package io.nexuspay.common.error;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

class ApiProblemFactoryTest {

    @Test
    void buildsRfc7807ProblemDetailWithExtensions() {
        URI instance = URI.create("/api/v1/ledger/transfers");
        ProblemDetail problem = ApiProblemFactory.conflict("Duplicate idempotency key", instance, "corr-42");

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getType()).isEqualTo(URI.create("https://nexuspay.io/problems/conflict"));
        assertThat(problem.getTitle()).isEqualTo("Conflict");
        assertThat(problem.getDetail()).isEqualTo("Duplicate idempotency key");
        assertThat(problem.getInstance()).isEqualTo(instance);
        assertThat(problem.getProperties())
                .containsEntry("errorCode", "conflict")
                .containsEntry("correlationId", "corr-42")
                .containsKey("timestamp");
    }

    @Test
    void buildsStandardHelperStatusesAndOmitsBlankCorrelationId() {
        ProblemDetail notFound = ApiProblemFactory.notFound("Account missing", null, " ");
        assertThat(notFound.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(notFound.getProperties()).doesNotContainKey("correlationId");

        assertThat(ApiProblemFactory.badRequest("Invalid amount", null, "c1").getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(ApiProblemFactory.unauthorized("Missing JWT", null, "c2").getStatus())
                .isEqualTo(HttpStatus.UNAUTHORIZED.value());
        assertThat(ApiProblemFactory.serviceUnavailable("Ledger unavailable", null, "c3").getStatus())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
    }

    @Test
    void createsDomainExceptionProblemDetail() {
        IdempotencyConflictException ex = new IdempotencyConflictException("Key already used with different payload");
        ProblemDetail problem = ApiProblemFactory.fromException(ex, URI.create("/api/v1/ledger/transfers"), "c9");

        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ex.getErrorCode()).isEqualTo("idempotency-conflict");
        assertThat(problem.getType()).isEqualTo(URI.create("https://nexuspay.io/problems/idempotency-conflict"));
        assertThat(problem.getDetail()).isEqualTo("Key already used with different payload");
        assertThat(problem.getProperties()).containsEntry("correlationId", "c9");
    }
}
