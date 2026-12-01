package com.portfolio.wallet.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Locale;

public record CreateWalletRequest(
        @NotBlank(message = "Owner name is required")
        @Size(min = 2, max = 120, message = "Owner name must be between 2 and 120 characters")
        String ownerName,

        @NotBlank(message = "Currency is required")
        @Pattern(regexp = "^[A-Z]{3}$", message = "Currency must be a 3-letter ISO-4217 code")
        String currency,

        @NotNull(message = "Initial balance is required")
        @Min(value = 0, message = "Initial balance cannot be negative")
        @Max(value = 100_000_000_000L, message = "Initial balance exceeds maximum allowed limit")
        Long initialBalanceCents
) {
    public CreateWalletRequest {
        ownerName = ownerName == null ? null : ownerName.trim();
        currency = currency == null ? null : currency.trim().toUpperCase(Locale.ROOT);
    }
}
