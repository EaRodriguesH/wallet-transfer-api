package com.portfolio.wallet.dto;

import com.portfolio.wallet.model.LedgerEntry;
import com.portfolio.wallet.model.Transfer;

import java.time.Instant;
import java.util.List;

public record TransferResponse(
        Long id,
        String idempotencyKey,
        Long sourceWalletId,
        Long targetWalletId,
        long amountCents,
        String currency,
        String description,
        Instant createdAt,
        List<LedgerEntryResponse> entries
) {
    public static TransferResponse from(Transfer transfer, List<LedgerEntry> entries) {
        return new TransferResponse(
                transfer.getId(),
                transfer.getIdempotencyKey(),
                transfer.getSourceWalletId(),
                transfer.getTargetWalletId(),
                transfer.getAmountCents(),
                transfer.getCurrency(),
                transfer.getDescription(),
                transfer.getCreatedAt(),
                entries.stream().map(LedgerEntryResponse::from).toList()
        );
    }
}
