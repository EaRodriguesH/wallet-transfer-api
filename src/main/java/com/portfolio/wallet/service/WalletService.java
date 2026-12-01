package com.portfolio.wallet.service;

import com.portfolio.wallet.dto.CreateWalletRequest;
import com.portfolio.wallet.dto.LedgerEntryResponse;
import com.portfolio.wallet.dto.PagedResponse;
import com.portfolio.wallet.dto.WalletResponse;
import com.portfolio.wallet.exception.InvalidTransferException;
import com.portfolio.wallet.exception.ResourceNotFoundException;
import com.portfolio.wallet.model.LedgerEntry;
import com.portfolio.wallet.model.LedgerEntryType;
import com.portfolio.wallet.model.Wallet;
import com.portfolio.wallet.repository.LedgerEntryRepository;
import com.portfolio.wallet.repository.WalletRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Currency;

@Service
public class WalletService {

    private static final int MAX_PAGE_SIZE = 100;

    private final WalletRepository walletRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final Clock clock;

    public WalletService(
            WalletRepository walletRepository,
            LedgerEntryRepository ledgerEntryRepository,
            Clock clock) {
        this.walletRepository = walletRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.clock = clock;
    }

    @Transactional
    public WalletResponse createWallet(CreateWalletRequest request) {
        validateIsoCurrency(request.currency());

        Instant now = Instant.now(clock);
        Wallet wallet = walletRepository.save(
                new Wallet(request.ownerName(), request.currency(), request.initialBalanceCents(), now));

        if (request.initialBalanceCents() > 0) {
            ledgerEntryRepository.save(new LedgerEntry(
                    wallet.getId(),
                    null,
                    LedgerEntryType.INITIAL_FUNDING,
                    request.initialBalanceCents(),
                    wallet.getBalanceCents(),
                    now));
        }

        return WalletResponse.from(wallet);
    }

    @Transactional(readOnly = true)
    public WalletResponse getWallet(Long id) {
        Wallet wallet = walletRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found: " + id));
        return WalletResponse.from(wallet);
    }

    @Transactional(readOnly = true)
    public PagedResponse<LedgerEntryResponse> getLedger(Long walletId, int page, int size) {
        if (!walletRepository.existsById(walletId)) {
            throw new ResourceNotFoundException("Wallet not found: " + walletId);
        }
        int safePage = Math.max(page, 0);
        int safeSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
        Page<LedgerEntryResponse> result = ledgerEntryRepository
                .findByWalletIdOrderByIdDesc(walletId, PageRequest.of(safePage, safeSize))
                .map(LedgerEntryResponse::from);
        return PagedResponse.from(result);
    }

    private void validateIsoCurrency(String currencyCode) {
        try {
            Currency.getInstance(currencyCode);
        } catch (IllegalArgumentException ex) {
            throw new InvalidTransferException("Unsupported ISO-4217 currency code: " + currencyCode);
        }
    }
}
