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
import java.util.Set;

@Service
public class WalletService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_PAGE_NUMBER = 10_000;
    private static final Set<String> NON_CIRCULATING_CODES = Set.of(
            "XXX", "XTS", "XAU", "XAG", "XPT", "XPD",
            "XBA", "XBB", "XBC", "XBD", "XDR", "XSU", "XUA"
    );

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
        if (page < 0 || page > MAX_PAGE_NUMBER) {
            throw new InvalidTransferException("Parameter 'page' must be between 0 and " + MAX_PAGE_NUMBER);
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidTransferException("Parameter 'size' must be between 1 and " + MAX_PAGE_SIZE);
        }
        if (!walletRepository.existsById(walletId)) {
            throw new ResourceNotFoundException("Wallet not found: " + walletId);
        }
        Page<LedgerEntryResponse> result = ledgerEntryRepository
                .findByWalletIdOrderByIdDesc(walletId, PageRequest.of(page, size))
                .map(LedgerEntryResponse::from);
        return PagedResponse.from(result);
    }

    private void validateIsoCurrency(String currencyCode) {
        try {
            Currency currency = Currency.getInstance(currencyCode);
            if (NON_CIRCULATING_CODES.contains(currencyCode) || currency.getDefaultFractionDigits() != 2) {
                throw new InvalidTransferException(
                        "Currency must be a standard 2-decimal ISO-4217 currency: " + currencyCode);
            }
        } catch (IllegalArgumentException ex) {
            throw new InvalidTransferException("Unsupported ISO-4217 currency code: " + currencyCode);
        }
    }
}
