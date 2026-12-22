package io.nexuspay.saga.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

public record CrossBorderSagaRequest(
        @NotNull UUID sourceAccountId,
        @NotNull UUID destinationAccountId,
        @NotNull @DecimalMin("0.01") BigDecimal amount,
        @NotBlank String sourceCurrency,
        @NotBlank String targetCurrency,
        String description,
        String simulateFailureStep
) {
}
