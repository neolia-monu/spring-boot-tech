package io.nexuspay.graphql.model;

import java.util.List;

public record SettlementQueryResult(
        List<SettlementBatchView> batches,
        boolean degraded
) {
}
