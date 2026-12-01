package com.portfolio.wallet.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateTransferRequest(
        @NotNull(message = "Source wallet ID is required")
        Long sourceWalletId,

        @NotNull(message = "Target wallet ID is required")
        Long targetWalletId,

        @NotNull(message = "Amount in cents is required")
        @Min(value = 1, message = "Amount must be at least 1 cent")
        @Max(value = 100_000_000_000L, message = "Amount exceeds maximum allowed limit")
        Long amountCents,

        @Size(max = 200, message = "Description must be at most 200 characters")
        String description
) {
    public CreateTransferRequest {
        description = description == null ? null : description.trim();
        if (description != null && description.isEmpty()) {
            description = null;
        }
    }
}
