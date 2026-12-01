package com.portfolio.wallet.service;

import com.portfolio.wallet.dto.CreateTransferRequest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class RequestHasher {

    private RequestHasher() {
    }

    public static String sha256(CreateTransferRequest request) {
        String canonical = request.sourceWalletId() + "|"
                + request.targetWalletId() + "|"
                + request.amountCents() + "|"
                + (request.description() == null ? "" : request.description());
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm not available", ex);
        }
    }
}
