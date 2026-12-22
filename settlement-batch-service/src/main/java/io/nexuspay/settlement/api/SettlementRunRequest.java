package io.nexuspay.settlement.api;

import java.time.LocalDate;

public record SettlementRunRequest(LocalDate settlementDate) {
}
