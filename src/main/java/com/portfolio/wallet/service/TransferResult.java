package com.portfolio.wallet.service;

import com.portfolio.wallet.dto.TransferResponse;

public record TransferResult(TransferResponse transfer, boolean replayed) {
}
