package io.nexuspay.query.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "account_projections")
public class AccountProjectionEntity {

    @Id
    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Column(name = "account_number", nullable = false, length = 64)
    private String accountNumber;

    @Column(name = "owner_name", nullable = false)
    private String ownerName;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal balance;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "ledger_version", nullable = false)
    private long ledgerVersion;

    @Column(name = "last_event_id")
    private UUID lastEventId;

    @Column(name = "last_event_at")
    private Instant lastEventAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AccountProjectionEntity() {
    }

    public static AccountProjectionEntity create(
            UUID accountId,
            String accountNumber,
            String ownerName,
            String currency,
            BigDecimal balance,
            String status,
            long ledgerVersion,
            UUID eventId,
            Instant eventAt
    ) {
        AccountProjectionEntity entity = new AccountProjectionEntity();
        entity.accountId = accountId;
        entity.accountNumber = accountNumber;
        entity.ownerName = ownerName;
        entity.currency = currency.toUpperCase();
        entity.balance = balance.setScale(4, RoundingMode.HALF_UP);
        entity.status = status == null ? "ACTIVE" : status;
        entity.ledgerVersion = ledgerVersion;
        entity.lastEventId = eventId;
        entity.lastEventAt = eventAt;
        entity.updatedAt = Instant.now();
        return entity;
    }

    public boolean applyIfNewer(BigDecimal newBalance, long incomingVersion, UUID eventId, Instant eventAt) {
        if (incomingVersion < this.ledgerVersion) {
            return false;
        }
        this.balance = newBalance.setScale(4, RoundingMode.HALF_UP);
        this.ledgerVersion = incomingVersion;
        this.lastEventId = eventId;
        this.lastEventAt = eventAt;
        this.updatedAt = Instant.now();
        return true;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public String getStatus() {
        return status;
    }

    public long getLedgerVersion() {
        return ledgerVersion;
    }

    public UUID getLastEventId() {
        return lastEventId;
    }

    public Instant getLastEventAt() {
        return lastEventAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
