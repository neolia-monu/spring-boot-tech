package io.nexuspay.graphql.api;

import io.nexuspay.graphql.client.AccountQueryClient;
import io.nexuspay.graphql.client.LedgerClient;
import io.nexuspay.graphql.client.SettlementClient;
import io.nexuspay.graphql.model.AccountView;
import io.nexuspay.graphql.model.LedgerEntryView;
import io.nexuspay.graphql.model.PlatformOverviewView;
import io.nexuspay.graphql.model.SettlementBatchView;
import io.nexuspay.graphql.model.SettlementQueryResult;
import io.nexuspay.graphql.model.StatementEntryView;
import io.nexuspay.graphql.model.TransferView;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Controller
public class NexusPayGraphQlController {

    private final AccountQueryClient accountQueryClient;
    private final LedgerClient ledgerClient;
    private final SettlementClient settlementClient;

    public NexusPayGraphQlController(
            AccountQueryClient accountQueryClient,
            LedgerClient ledgerClient,
            SettlementClient settlementClient
    ) {
        this.accountQueryClient = accountQueryClient;
        this.ledgerClient = ledgerClient;
        this.settlementClient = settlementClient;
    }

    @QueryMapping
    public AccountView account(@Argument String id) {
        return accountQueryClient.getAccount(UUID.fromString(id));
    }

    @QueryMapping
    public TransferView transfer(@Argument String id) {
        return ledgerClient.getTransfer(UUID.fromString(id));
    }

    @QueryMapping
    public List<SettlementBatchView> settlementBatches(@Argument String settlementDate) {
        return settlementClient.listBatches(settlementDate).batches();
    }

    @QueryMapping
    public PlatformOverviewView platformOverview(
            @Argument String accountId,
            @Argument String transferId,
            @Argument String settlementDate
    ) {
        List<String> degradedServices = new ArrayList<>();
        int checkedServices = 2;

        AccountView account = accountQueryClient.getAccount(UUID.fromString(accountId));
        if (account != null && account.isFallback()) {
            degradedServices.add("account-query-service");
        }

        TransferView transfer = null;
        if (transferId != null && !transferId.isBlank()) {
            checkedServices++;
            transfer = ledgerClient.getTransfer(UUID.fromString(transferId));
            if (transfer != null && transfer.isDegraded()) {
                degradedServices.add("ledger-service");
            }
        }

        SettlementQueryResult settlements = settlementClient.listBatches(settlementDate);
        if (settlements.degraded()) {
            degradedServices.add("settlement-batch-service");
        }

        String serviceStatus;
        if (degradedServices.isEmpty()) {
            serviceStatus = "OK";
        } else if (degradedServices.size() < checkedServices) {
            serviceStatus = "PARTIAL";
        } else {
            serviceStatus = "DEGRADED";
        }

        return new PlatformOverviewView(
                account,
                transfer,
                settlements.batches(),
                serviceStatus,
                List.copyOf(degradedServices)
        );
    }

    @SchemaMapping(typeName = "Account", field = "recentTransfers")
    public List<StatementEntryView> recentTransfers(AccountView account) {
        if (account == null || account.isFallback() || account.id() == null || account.id().isBlank()) {
            return List.of();
        }
        return accountQueryClient.getStatementEntries(UUID.fromString(account.id()));
    }

    @SchemaMapping(typeName = "Transfer", field = "sourceAccount")
    public AccountView sourceAccount(TransferView transfer) {
        if (transfer == null || transfer.isDegraded() || transfer.sourceAccountId() == null || transfer.sourceAccountId().isBlank()) {
            return null;
        }
        return accountQueryClient.getAccount(UUID.fromString(transfer.sourceAccountId()));
    }

    @SchemaMapping(typeName = "Transfer", field = "destinationAccount")
    public AccountView destinationAccount(TransferView transfer) {
        if (transfer == null || transfer.isDegraded() || transfer.destinationAccountId() == null || transfer.destinationAccountId().isBlank()) {
            return null;
        }
        return accountQueryClient.getAccount(UUID.fromString(transfer.destinationAccountId()));
    }

    @SchemaMapping(typeName = "StatementEntry", field = "transfer")
    public TransferView entryTransfer(StatementEntryView entry) {
        if (entry == null || entry.transferId() == null || entry.transferId().isBlank()) {
            return null;
        }
        return ledgerClient.getTransfer(UUID.fromString(entry.transferId()));
    }

    @SchemaMapping(typeName = "LedgerEntry", field = "account")
    public AccountView ledgerEntryAccount(LedgerEntryView entry) {
        if (entry == null || entry.accountId() == null || entry.accountId().isBlank()) {
            return null;
        }
        return accountQueryClient.getAccount(UUID.fromString(entry.accountId()));
    }
}
