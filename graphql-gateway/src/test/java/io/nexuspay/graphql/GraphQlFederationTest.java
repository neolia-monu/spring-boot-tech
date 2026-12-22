package io.nexuspay.graphql;

import io.nexuspay.graphql.client.AccountQueryClient;
import io.nexuspay.graphql.client.LedgerClient;
import io.nexuspay.graphql.client.SettlementClient;
import io.nexuspay.graphql.model.AccountView;
import io.nexuspay.graphql.model.LedgerEntryView;
import io.nexuspay.graphql.model.SettlementBatchView;
import io.nexuspay.graphql.model.SettlementQueryResult;
import io.nexuspay.graphql.model.StatementEntryView;
import io.nexuspay.graphql.model.TransferView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.graphql.test.autoconfigure.tester.AutoConfigureGraphQlTester;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@SpringBootTest
@AutoConfigureGraphQlTester
@ActiveProfiles("test")
class GraphQlFederationTest {

    private static final UUID ACCOUNT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID DEST_ACCOUNT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID TRANSFER_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID BATCH_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");

    @Autowired
    private GraphQlTester graphQlTester;

    @MockitoBean
    private AccountQueryClient accountQueryClient;

    @MockitoBean
    private LedgerClient ledgerClient;

    @MockitoBean
    private SettlementClient settlementClient;

    private AccountView sourceAccount;
    private TransferView transfer;
    private SettlementBatchView batch;

    @BeforeEach
    void setUp() {
        sourceAccount = new AccountView(
                ACCOUNT_ID.toString(),
                "ACC-0001",
                "Alice",
                "USD",
                "1250.5000",
                "ACTIVE",
                3L,
                "2026-12-22T10:00:00Z",
                false,
                "CACHE_HIT",
                "redis-cache"
        );
        transfer = new TransferView(
                TRANSFER_ID.toString(),
                ACCOUNT_ID.toString(),
                DEST_ACCOUNT_ID.toString(),
                "100.0000",
                "USD",
                "Invoice payment",
                "COMPLETED",
                "idem-1",
                "corr-1",
                "2026-12-22T10:05:00Z",
                List.of(new LedgerEntryView(
                        UUID.randomUUID().toString(),
                        ACCOUNT_ID.toString(),
                        "DEBIT",
                        "100.0000",
                        "USD",
                        "1150.5000",
                        "2026-12-22T10:05:00Z"
                ))
        );
        batch = new SettlementBatchView(
                BATCH_ID.toString(),
                "2026-12-22",
                42L,
                "USD",
                10,
                "5000.0000",
                0,
                "COMPLETED",
                "2026-12-22T12:00:00Z"
        );

        when(accountQueryClient.getAccount(ACCOUNT_ID)).thenReturn(sourceAccount);
        when(accountQueryClient.getStatementEntries(ACCOUNT_ID)).thenReturn(List.of(
                new StatementEntryView(
                        UUID.randomUUID().toString(),
                        TRANSFER_ID.toString(),
                        DEST_ACCOUNT_ID.toString(),
                        "DEBIT",
                        "100.0000",
                        "USD",
                        "1150.5000",
                        "Invoice payment",
                        "corr-1",
                        "2026-12-22T10:05:00Z"
                )
        ));
        when(ledgerClient.getTransfer(TRANSFER_ID)).thenReturn(transfer);
        when(settlementClient.listBatches(null)).thenReturn(new SettlementQueryResult(List.of(batch), false));
        when(settlementClient.listBatches("2026-12-22")).thenReturn(new SettlementQueryResult(List.of(batch), false));
    }

    @Test
    void unifiedAccountQueryReturnsAccountAndStatement() {
        graphQlTester.document("""
                        query($id: ID!) {
                          account(id: $id) {
                            id
                            accountNumber
                            ownerName
                            balance
                            dataFreshness
                            recentTransfers {
                              transferId
                              direction
                              amount
                            }
                          }
                        }
                        """)
                .variable("id", ACCOUNT_ID.toString())
                .execute()
                .path("account.accountNumber").entity(String.class).isEqualTo("ACC-0001")
                .path("account.ownerName").entity(String.class).isEqualTo("Alice")
                .path("account.balance").entity(String.class).isEqualTo("1250.5000")
                .path("account.dataFreshness").entity(String.class).isEqualTo("CACHE_HIT")
                .path("account.recentTransfers[0].transferId").entity(String.class).isEqualTo(TRANSFER_ID.toString())
                .path("account.recentTransfers[0].direction").entity(String.class).isEqualTo("DEBIT");
    }

    @Test
    void unifiedTransferQueryResolvesEntriesAndSourceAccount() {
        graphQlTester.document("""
                        query($id: ID!) {
                          transfer(id: $id) {
                            id
                            amount
                            status
                            entries {
                              entryType
                              amount
                            }
                            sourceAccount {
                              accountNumber
                              ownerName
                            }
                          }
                        }
                        """)
                .variable("id", TRANSFER_ID.toString())
                .execute()
                .path("transfer.amount").entity(String.class).isEqualTo("100.0000")
                .path("transfer.status").entity(String.class).isEqualTo("COMPLETED")
                .path("transfer.entries[0].entryType").entity(String.class).isEqualTo("DEBIT")
                .path("transfer.sourceAccount.accountNumber").entity(String.class).isEqualTo("ACC-0001");
    }

    @Test
    void settlementBatchesQueryReturnsBatches() {
        graphQlTester.document("""
                        query($date: String) {
                          settlementBatches(settlementDate: $date) {
                            id
                            settlementDate
                            jobExecutionId
                            itemCount
                            totalAmount
                            status
                          }
                        }
                        """)
                .variable("date", "2026-12-22")
                .execute()
                .path("settlementBatches[0].id").entity(String.class).isEqualTo(BATCH_ID.toString())
                .path("settlementBatches[0].jobExecutionId").entity(Integer.class).isEqualTo(42)
                .path("settlementBatches[0].status").entity(String.class).isEqualTo("COMPLETED");
    }

    @Test
    void platformOverviewAggregatesAllThreeServices() {
        graphQlTester.document("""
                        query($accountId: ID!, $transferId: ID) {
                          platformOverview(accountId: $accountId, transferId: $transferId) {
                            serviceStatus
                            degradedServices
                            account { id balance }
                            transfer { id status }
                            settlementBatches { id totalAmount }
                          }
                        }
                        """)
                .variable("accountId", ACCOUNT_ID.toString())
                .variable("transferId", TRANSFER_ID.toString())
                .execute()
                .path("platformOverview.serviceStatus").entity(String.class).isEqualTo("OK")
                .path("platformOverview.degradedServices").entityList(String.class).hasSize(0)
                .path("platformOverview.account.balance").entity(String.class).isEqualTo("1250.5000")
                .path("platformOverview.transfer.status").entity(String.class).isEqualTo("COMPLETED")
                .path("platformOverview.settlementBatches[0].totalAmount").entity(String.class).isEqualTo("5000.0000");
    }

    @Test
    void federationServiceSdlExposesKeysAndFederationDirective() {
        String sdl = graphQlTester.document("""
                        query {
                          _service {
                            sdl
                          }
                        }
                        """)
                .execute()
                .path("_service.sdl")
                .entity(String.class)
                .get();

        assertThat(sdl)
                .contains("@key")
                .contains("type Account")
                .contains("type Transfer")
                .contains("type SettlementBatch")
                .contains("type PlatformOverview");
    }

    @Test
    void federationEntitiesQueryResolvesAccountTransferAndBatch() {
        List<Map<String, Object>> representations = List.of(
                Map.of("__typename", "Account", "id", ACCOUNT_ID.toString()),
                Map.of("__typename", "Transfer", "id", TRANSFER_ID.toString()),
                Map.of("__typename", "SettlementBatch", "id", BATCH_ID.toString())
        );

        graphQlTester.document("""
                        query($reps: [_Any!]!) {
                          _entities(representations: $reps) {
                            __typename
                            ... on Account { id accountNumber }
                            ... on Transfer { id status }
                            ... on SettlementBatch { id settlementDate }
                          }
                        }
                        """)
                .variable("reps", representations)
                .execute()
                .path("_entities[0].__typename").entity(String.class).isEqualTo("Account")
                .path("_entities[0].accountNumber").entity(String.class).isEqualTo("ACC-0001")
                .path("_entities[1].__typename").entity(String.class).isEqualTo("Transfer")
                .path("_entities[1].status").entity(String.class).isEqualTo("COMPLETED")
                .path("_entities[2].__typename").entity(String.class).isEqualTo("SettlementBatch")
                .path("_entities[2].settlementDate").entity(String.class).isEqualTo("2026-12-22");
    }
}
