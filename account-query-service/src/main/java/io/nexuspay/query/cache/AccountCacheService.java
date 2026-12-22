package io.nexuspay.query.cache;

import io.nexuspay.query.api.dto.AccountBalanceResponse;
import io.nexuspay.query.api.dto.AccountStatementResponse;
import io.nexuspay.query.domain.AccountProjectionEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

@Service
public class AccountCacheService {

    private static final Logger log = LoggerFactory.getLogger(AccountCacheService.class);
    private static final String BALANCE_PREFIX = "account:balance:";
    private static final String STATEMENT_PREFIX = "account:statement:";

    private final StringRedisTemplate redisTemplate;
    private final JsonMapper jsonMapper;
    private final Duration cacheTtl;

    public AccountCacheService(
            StringRedisTemplate redisTemplate,
            JsonMapper jsonMapper,
            @Value("${nexuspay.account-query.cache-ttl-seconds:60}") long cacheTtlSeconds
    ) {
        this.redisTemplate = redisTemplate;
        this.jsonMapper = jsonMapper;
        this.cacheTtl = Duration.ofSeconds(cacheTtlSeconds);
    }

    public Optional<AccountBalanceResponse> getBalance(UUID accountId) {
        try {
            String raw = redisTemplate.opsForValue().get(balanceKey(accountId));
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(jsonMapper.readValue(raw, AccountBalanceResponse.class));
        } catch (Exception ex) {
            log.warn("Redis balance cache read failed for {}: {}", accountId, ex.getMessage());
            return Optional.empty();
        }
    }

    public void warmBalance(AccountProjectionEntity entity) {
        AccountBalanceResponse dto = new AccountBalanceResponse(
                entity.getAccountId(),
                entity.getAccountNumber(),
                entity.getOwnerName(),
                entity.getCurrency(),
                entity.getBalance(),
                entity.getStatus(),
                entity.getLedgerVersion(),
                entity.getUpdatedAt(),
                false,
                "CACHE_HIT",
                "redis-cache"
        );
        try {
            redisTemplate.opsForValue().set(balanceKey(entity.getAccountId()), jsonMapper.writeValueAsString(dto), cacheTtl);
        } catch (Exception ex) {
            log.warn("Redis balance cache write failed for {}: {}", entity.getAccountId(), ex.getMessage());
        }
    }

    public Optional<AccountStatementResponse> getStatement(UUID accountId) {
        try {
            String raw = redisTemplate.opsForValue().get(statementKey(accountId));
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(jsonMapper.readValue(raw, AccountStatementResponse.class));
        } catch (Exception ex) {
            log.warn("Redis statement cache read failed for {}: {}", accountId, ex.getMessage());
            return Optional.empty();
        }
    }

    public void putStatement(AccountStatementResponse statement) {
        try {
            AccountStatementResponse cacheValue = statement.withMetadata(false, "CACHE_HIT", "redis-cache");
            redisTemplate.opsForValue().set(statementKey(statement.accountId()), jsonMapper.writeValueAsString(cacheValue), cacheTtl);
        } catch (Exception ex) {
            log.warn("Redis statement cache write failed for {}: {}", statement.accountId(), ex.getMessage());
        }
    }

    public void evictStatement(UUID accountId) {
        try {
            redisTemplate.delete(statementKey(accountId));
        } catch (Exception ex) {
            log.warn("Redis statement cache eviction failed for {}: {}", accountId, ex.getMessage());
        }
    }

    public void evictBalance(UUID accountId) {
        try {
            redisTemplate.delete(balanceKey(accountId));
        } catch (Exception ex) {
            log.warn("Redis balance cache eviction failed for {}: {}", accountId, ex.getMessage());
        }
    }

    private String balanceKey(UUID accountId) {
        return BALANCE_PREFIX + accountId;
    }

    private String statementKey(UUID accountId) {
        return STATEMENT_PREFIX + accountId;
    }
}
