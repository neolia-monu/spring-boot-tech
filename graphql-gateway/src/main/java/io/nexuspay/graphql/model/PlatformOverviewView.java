package io.nexuspay.graphql.model;

import java.util.List;

public record PlatformOverviewView(
        AccountView account,
        TransferView transfer,
        List<SettlementBatchView> settlementBatches,
        String serviceStatus,
        List<String> degradedServices
) {
}
