package io.nexuspay.ledger.service;

import io.nexuspay.ledger.api.dto.TransferRequest;

import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class RequestHasher {

    private RequestHasher() {
    }

    public static String sha256Transfer(TransferRequest request) {
        String canonical = String.join("|",
                request.sourceAccountId().toString(),
                request.destinationAccountId().toString(),
                request.amount().setScale(4, RoundingMode.HALF_UP).toPlainString(),
                request.currency().toUpperCase(),
                request.description() == null ? "" : request.description().trim()
        );
        return sha256(canonical);
    }

    public static String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
