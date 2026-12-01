package com.portfolio.wallet.dto;

import com.portfolio.wallet.model.LedgerEntry;
import com.portfolio.wallet.model.LedgerEntryType;

import java.time.Instant;

public record LedgerEntryResponse(
        Long id,
        Long walletId,
        Long transferId,
        LedgerEntryType entryType,
        long signedAmountCents,
        long balanceAfterCents,
        Instant createdAt
) {
    public static LedgerEntryResponse from(LedgerEntry entry) {
        return new LedgerEntryResponse(
                entry.getId(),
                entry.getWalletId(),
                entry.getTransferId(),
                entry.getEntryType(),
                entry.getSignedAmountCents(),
                entry.getBalanceAfterCents(),
                entry.getCreatedAt()
        );
    }
}
