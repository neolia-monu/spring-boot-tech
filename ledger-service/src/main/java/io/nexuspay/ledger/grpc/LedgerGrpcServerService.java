package io.nexuspay.ledger.grpc;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import io.nexuspay.common.error.ResourceNotFoundException;
import io.nexuspay.grpc.ledger.v1.CheckSufficientFundsRequest;
import io.nexuspay.grpc.ledger.v1.CheckSufficientFundsResponse;
import io.nexuspay.grpc.ledger.v1.GetAccountBalanceRequest;
import io.nexuspay.grpc.ledger.v1.GetAccountBalanceResponse;
import io.nexuspay.grpc.ledger.v1.GetTransferStatusRequest;
import io.nexuspay.grpc.ledger.v1.GetTransferStatusResponse;
import io.nexuspay.grpc.ledger.v1.LedgerGrpcServiceGrpc;
import io.nexuspay.ledger.api.dto.AccountResponse;
import io.nexuspay.ledger.api.dto.TransferResponse;
import io.nexuspay.ledger.service.LedgerService;
import org.springframework.grpc.server.service.GrpcService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

@GrpcService
public class LedgerGrpcServerService extends LedgerGrpcServiceGrpc.LedgerGrpcServiceImplBase {

    private final LedgerService ledgerService;

    public LedgerGrpcServerService(LedgerService ledgerService) {
        this.ledgerService = ledgerService;
    }

    @Override
    public void getAccountBalance(
            GetAccountBalanceRequest request,
            StreamObserver<GetAccountBalanceResponse> responseObserver
    ) {
        try {
            UUID accountId = parseUuid(request.getAccountId(), "account_id");
            AccountResponse account = ledgerService.getAccount(accountId);
            responseObserver.onNext(GetAccountBalanceResponse.newBuilder()
                    .setAccountId(account.id().toString())
                    .setAccountNumber(account.accountNumber())
                    .setOwnerName(account.ownerName())
                    .setCurrency(account.currency())
                    .setBalance(account.balance().toPlainString())
                    .setStatus(account.status())
                    .setVersion(account.version())
                    .setUpdatedAt(account.updatedAt().toString())
                    .build());
            responseObserver.onCompleted();
        } catch (Exception ex) {
            responseObserver.onError(toStatusException(ex));
        }
    }

    @Override
    public void getTransferStatus(
            GetTransferStatusRequest request,
            StreamObserver<GetTransferStatusResponse> responseObserver
    ) {
        try {
            UUID transferId = parseUuid(request.getTransferId(), "transfer_id");
            TransferResponse transfer = ledgerService.getTransfer(transferId);
            responseObserver.onNext(GetTransferStatusResponse.newBuilder()
                    .setTransferId(transfer.transferId().toString())
                    .setSourceAccountId(transfer.sourceAccountId().toString())
                    .setDestinationAccountId(transfer.destinationAccountId().toString())
                    .setAmount(transfer.amount().toPlainString())
                    .setCurrency(transfer.currency())
                    .setStatus(transfer.status())
                    .setIdempotencyKey(nullToEmpty(transfer.idempotencyKey()))
                    .setCorrelationId(nullToEmpty(transfer.correlationId()))
                    .setCreatedAt(transfer.createdAt().toString())
                    .build());
            responseObserver.onCompleted();
        } catch (Exception ex) {
            responseObserver.onError(toStatusException(ex));
        }
    }

    @Override
    public void checkSufficientFunds(
            CheckSufficientFundsRequest request,
            StreamObserver<CheckSufficientFundsResponse> responseObserver
    ) {
        try {
            UUID accountId = parseUuid(request.getAccountId(), "account_id");
            BigDecimal requestedAmount = parsePositiveAmount(request.getAmount());
            String currency = request.getCurrency() == null ? "" : request.getCurrency().trim().toUpperCase();
            if (currency.isEmpty()) {
                throw new IllegalArgumentException("currency is required");
            }

            AccountResponse account = ledgerService.getAccount(accountId);
            if (!account.currency().equalsIgnoreCase(currency)) {
                throw new IllegalArgumentException(
                        "Currency mismatch for account " + accountId + ": expected " + account.currency() + " but got " + currency
                );
            }

            boolean sufficient = account.balance().compareTo(requestedAmount) >= 0;
            responseObserver.onNext(CheckSufficientFundsResponse.newBuilder()
                    .setAccountId(account.id().toString())
                    .setSufficient(sufficient)
                    .setAvailableBalance(account.balance().toPlainString())
                    .setRequestedAmount(requestedAmount.toPlainString())
                    .setCurrency(account.currency())
                    .build());
            responseObserver.onCompleted();
        } catch (Exception ex) {
            responseObserver.onError(toStatusException(ex));
        }
    }

    private static UUID parseUuid(String raw, String fieldName) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid UUID for " + fieldName + ": " + raw, ex);
        }
    }

    private static BigDecimal parsePositiveAmount(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("amount is required");
        }
        try {
            BigDecimal amount = new BigDecimal(raw.trim()).setScale(4, RoundingMode.HALF_UP);
            if (amount.signum() <= 0) {
                throw new IllegalArgumentException("amount must be positive: " + raw);
            }
            return amount;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid decimal amount: " + raw, ex);
        }
    }

    private static RuntimeException toStatusException(Exception ex) {
        if (ex instanceof ResourceNotFoundException) {
            return Status.NOT_FOUND.withDescription(ex.getMessage()).withCause(ex).asRuntimeException();
        }
        if (ex instanceof IllegalArgumentException) {
            return Status.INVALID_ARGUMENT.withDescription(ex.getMessage()).withCause(ex).asRuntimeException();
        }
        return Status.INTERNAL.withDescription("Ledger gRPC error").withCause(ex).asRuntimeException();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
