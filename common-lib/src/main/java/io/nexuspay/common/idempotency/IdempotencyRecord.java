package io.nexuspay.common.idempotency;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

public record IdempotencyRecord(
        @JsonProperty("idempotency_key") String idempotencyKey,
        @JsonProperty("request_hash") String requestHash,
        @JsonProperty("response_status") int responseStatus,
        @JsonProperty("response_body") String responseBody,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("expires_at") Instant expiresAt
) {
    public boolean isExpiredAt(Instant now) {
        return expiresAt != null && now.isAfter(expiresAt);
    }
}
