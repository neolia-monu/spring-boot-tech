package io.nexuspay.query.service;

import io.nexuspay.query.api.dto.AccountBalanceResponse;
import io.nexuspay.query.api.dto.LedgerAccountSnapshot;
import io.nexuspay.query.cache.AccountCacheService;
import io.nexuspay.query.client.LedgerAuthoritativeClient;
import io.nexuspay.query.domain.AccountProjectionEntity;
import io.nexuspay.query.repository.AccountProjectionRepository;
import io.nexuspay.query.repository.TransferHistoryProjectionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountQueryServiceTest {

    @Mock
    private AccountProjectionRepository accountProjectionRepository;
    @Mock
    private TransferHistoryProjectionRepository transferHistoryRepository;
    @Mock
    private AccountCacheService accountCacheService;
    @Mock
    private LedgerAuthoritativeClient ledgerClient;

    private AccountQueryService queryService;

    @BeforeEach
    void setUp() {
        queryService = new AccountQueryService(
                accountProjectionRepository,
                transferHistoryRepository,
                accountCacheService,
                ledgerClient
        );
    }

    @Test
    void getBalanceReturnsCacheHitWithoutQueryingDatabase() {
        UUID id = UUID.randomUUID();
        AccountBalanceResponse cached = new AccountBalanceResponse(
                id, "ACC-1", "Alice", "USD", new BigDecimal("500.0000"),
                "ACTIVE", 2L, Instant.now(), false, "CACHE_HIT", "redis-cache"
        );
        when(accountCacheService.getBalance(id)).thenReturn(Optional.of(cached));

        AccountBalanceResponse result = queryService.getBalance(id);

        assertThat(result.source()).isEqualTo("redis-cache");
        assertThat(result.dataFreshness()).isEqualTo("CACHE_HIT");
        assertThat(result.stale()).isFalse();
        verify(accountProjectionRepository, never()).findById(id);
    }

    @Test
    void getBalancePopulatesRedisOnCacheMiss() {
        UUID id = UUID.randomUUID();
        AccountProjectionEntity projection = AccountProjectionEntity.create(
                id, "ACC-2", "Bob", "USD", new BigDecimal("300.0000"), "ACTIVE", 1L, UUID.randomUUID(), Instant.now()
        );
        when(accountCacheService.getBalance(id)).thenReturn(Optional.empty());
        when(accountProjectionRepository.findById(id)).thenReturn(Optional.of(projection));

        AccountBalanceResponse result = queryService.getBalance(id);

        assertThat(result.balance()).isEqualByComparingTo("300.0000");
        assertThat(result.source()).isEqualTo("postgres-replica");
        assertThat(result.dataFreshness()).isEqualTo("DB_FALLBACK_CACHED");
        assertThat(result.stale()).isFalse();
        verify(accountCacheService).warmBalance(projection);
    }

    @Test
    void getAuthoritativeBalanceReturnsCpSnapshotWhenLedgerIsHealthy() {
        UUID id = UUID.randomUUID();
        LedgerAccountSnapshot snapshot = new LedgerAccountSnapshot(
                id, "ACC-3", "Carol", "USD", new BigDecimal("999.0000"), "ACTIVE", 4L, Instant.now()
        );
        when(ledgerClient.fetchAccount(id, "corr-cp", null)).thenReturn(snapshot);

        AccountBalanceResponse result = queryService.getAuthoritativeBalance(id, "corr-cp", null);

        assertThat(result.stale()).isFalse();
        assertThat(result.dataFreshness()).isEqualTo("AUTHORITATIVE_CP");
        assertThat(result.source()).isEqualTo("ledger-service");
        assertThat(result.balance()).isEqualByComparingTo("999.0000");
    }

    @Test
    void authoritativeFallbackReturnsStaleCachedProjection() {
        UUID id = UUID.randomUUID();
        AccountBalanceResponse cached = new AccountBalanceResponse(
                id, "ACC-4", "Dave", "USD", new BigDecimal("120.0000"),
                "ACTIVE", 3L, Instant.now(), false, "CACHE_HIT", "redis-cache"
        );
        when(accountCacheService.getBalance(id)).thenReturn(Optional.of(cached));

        AccountBalanceResponse fallback = queryService.authoritativeFallback(
                id, "corr-fb", null, new RuntimeException("ledger-service down")
        );

        assertThat(fallback.stale()).isTrue();
        assertThat(fallback.dataFreshness()).isEqualTo("STALE_PROJECTION_FALLBACK");
        assertThat(fallback.source()).isEqualTo("redis-cache-stale");
        assertThat(fallback.balance()).isEqualByComparingTo("120.0000");
    }
}
