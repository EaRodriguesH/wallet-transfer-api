package com.portfolio.wallet.service;

import com.portfolio.wallet.dto.CreateTransferRequest;
import com.portfolio.wallet.dto.TransferResponse;
import com.portfolio.wallet.exception.IdempotencyConflictException;
import com.portfolio.wallet.exception.InsufficientBalanceException;
import com.portfolio.wallet.exception.InvalidTransferException;
import com.portfolio.wallet.exception.ResourceNotFoundException;
import com.portfolio.wallet.model.LedgerEntry;
import com.portfolio.wallet.model.LedgerEntryType;
import com.portfolio.wallet.model.Transfer;
import com.portfolio.wallet.model.Wallet;
import com.portfolio.wallet.repository.LedgerEntryRepository;
import com.portfolio.wallet.repository.TransferRepository;
import com.portfolio.wallet.repository.WalletRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Component
public class TransferExecutor {

    private final WalletRepository walletRepository;
    private final TransferRepository transferRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final Clock clock;

    public TransferExecutor(
            WalletRepository walletRepository,
            TransferRepository transferRepository,
            LedgerEntryRepository ledgerEntryRepository,
            Clock clock) {
        this.walletRepository = walletRepository;
        this.transferRepository = transferRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.clock = clock;
    }

    @Transactional
    public TransferResult executeTransfer(
            String idempotencyKey,
            String requestHash,
            CreateTransferRequest request) {
        Optional<Transfer> existing = transferRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return buildReplayResult(existing.get(), requestHash);
        }

        long firstId = Math.min(request.sourceWalletId(), request.targetWalletId());
        long secondId = Math.max(request.sourceWalletId(), request.targetWalletId());

        Wallet firstLocked = walletRepository.findByIdForUpdate(firstId)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found: " + firstId));
        Wallet secondLocked = walletRepository.findByIdForUpdate(secondId)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found: " + secondId));

        // Re-check idempotency after acquiring deterministic locks so concurrent retries
        // when balance only covers one transfer return the original transfer instead of 422.
        Optional<Transfer> existingAfterLock = transferRepository.findByIdempotencyKey(idempotencyKey);
        if (existingAfterLock.isPresent()) {
            return buildReplayResult(existingAfterLock.get(), requestHash);
        }

        Wallet source = request.sourceWalletId().equals(firstId) ? firstLocked : secondLocked;
        Wallet target = request.targetWalletId().equals(firstId) ? firstLocked : secondLocked;

        if (!source.getCurrency().equals(target.getCurrency())) {
            throw new InvalidTransferException(
                    "Currency mismatch between source (" + source.getCurrency()
                            + ") and target (" + target.getCurrency() + ") wallets");
        }

        long amount = request.amountCents();
        if (source.getBalanceCents() < amount) {
            throw new InsufficientBalanceException(
                    "Insufficient balance in wallet " + source.getId()
                            + ": available " + source.getBalanceCents() + " cents, required " + amount + " cents");
        }

        try {
            source.debit(amount);
            target.credit(amount);
        } catch (ArithmeticException ex) {
            throw new InvalidTransferException("Transfer would exceed maximum supported wallet balance");
        }

        Instant now = Instant.now(clock);
        Transfer transfer = transferRepository.saveAndFlush(new Transfer(
                idempotencyKey,
                requestHash,
                source.getId(),
                target.getId(),
                amount,
                source.getCurrency(),
                request.description(),
                now));

        LedgerEntry debitEntry = ledgerEntryRepository.save(new LedgerEntry(
                source.getId(),
                transfer.getId(),
                LedgerEntryType.DEBIT,
                -amount,
                source.getBalanceCents(),
                now));
        LedgerEntry creditEntry = ledgerEntryRepository.save(new LedgerEntry(
                target.getId(),
                transfer.getId(),
                LedgerEntryType.CREDIT,
                amount,
                target.getBalanceCents(),
                now));

        walletRepository.save(source);
        walletRepository.save(target);

        return new TransferResult(TransferResponse.from(transfer, List.of(debitEntry, creditEntry)), false);
    }

    @Transactional(readOnly = true)
    public TransferResult resolveExistingTransfer(String idempotencyKey, String requestHash) {
        Transfer existing = transferRepository.findByIdempotencyKey(idempotencyKey)
                .orElseThrow(() -> new IdempotencyConflictException(
                        "Concurrent request conflict for Idempotency-Key: " + idempotencyKey));
        return buildReplayResult(existing, requestHash);
    }

    @Transactional(readOnly = true)
    public TransferResponse getTransfer(Long id) {
        Transfer transfer = transferRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Transfer not found: " + id));
        List<LedgerEntry> entries = ledgerEntryRepository.findByTransferIdOrderByIdAsc(transfer.getId());
        return TransferResponse.from(transfer, entries);
    }

    private TransferResult buildReplayResult(Transfer existing, String requestHash) {
        if (!existing.getRequestHash().equals(requestHash)) {
            throw new IdempotencyConflictException(
                    "Idempotency-Key was already used with a different transfer payload");
        }
        List<LedgerEntry> entries = ledgerEntryRepository.findByTransferIdOrderByIdAsc(existing.getId());
        return new TransferResult(TransferResponse.from(existing, entries), true);
    }
}
