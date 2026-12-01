package com.portfolio.wallet.service;

import com.portfolio.wallet.dto.CreateTransferRequest;
import com.portfolio.wallet.dto.TransferResponse;
import com.portfolio.wallet.exception.InvalidTransferException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
public class TransferService {

    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;

    private final TransferExecutor transferExecutor;

    public TransferService(TransferExecutor transferExecutor) {
        this.transferExecutor = transferExecutor;
    }

    public TransferResult transfer(String rawIdempotencyKey, CreateTransferRequest request) {
        String idempotencyKey = validateIdempotencyKey(rawIdempotencyKey);
        if (request.sourceWalletId().equals(request.targetWalletId())) {
            throw new InvalidTransferException("Source and target wallets must be different");
        }

        String requestHash = RequestHasher.sha256(request);
        try {
            return transferExecutor.executeTransfer(idempotencyKey, requestHash, request);
        } catch (DataIntegrityViolationException ex) {
            return transferExecutor.resolveExistingTransfer(idempotencyKey, requestHash);
        }
    }

    public TransferResponse getTransfer(Long id) {
        return transferExecutor.getTransfer(id);
    }

    private String validateIdempotencyKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new InvalidTransferException("Header 'Idempotency-Key' must not be blank");
        }
        String trimmed = rawKey.trim();
        if (trimmed.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new InvalidTransferException(
                    "Header 'Idempotency-Key' must be at most " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }
        return trimmed;
    }
}
