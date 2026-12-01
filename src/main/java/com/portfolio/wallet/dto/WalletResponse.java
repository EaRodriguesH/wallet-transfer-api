package com.portfolio.wallet.dto;

import com.portfolio.wallet.model.Wallet;

import java.time.Instant;

public record WalletResponse(
        Long id,
        String ownerName,
        String currency,
        long balanceCents,
        Instant createdAt
) {
    public static WalletResponse from(Wallet wallet) {
        return new WalletResponse(
                wallet.getId(),
                wallet.getOwnerName(),
                wallet.getCurrency(),
                wallet.getBalanceCents(),
                wallet.getCreatedAt()
        );
    }
}
