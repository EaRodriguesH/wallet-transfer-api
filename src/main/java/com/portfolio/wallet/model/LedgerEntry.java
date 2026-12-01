package com.portfolio.wallet.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "ledger_entries")
public class LedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "wallet_id", nullable = false)
    private Long walletId;

    @Column(name = "transfer_id")
    private Long transferId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, length = 20)
    private LedgerEntryType entryType;

    @Column(name = "signed_amount_cents", nullable = false)
    private long signedAmountCents;

    @Column(name = "balance_after_cents", nullable = false)
    private long balanceAfterCents;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LedgerEntry() {
    }

    public LedgerEntry(
            Long walletId,
            Long transferId,
            LedgerEntryType entryType,
            long signedAmountCents,
            long balanceAfterCents,
            Instant createdAt) {
        this.walletId = walletId;
        this.transferId = transferId;
        this.entryType = entryType;
        this.signedAmountCents = signedAmountCents;
        this.balanceAfterCents = balanceAfterCents;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public Long getWalletId() {
        return walletId;
    }

    public Long getTransferId() {
        return transferId;
    }

    public LedgerEntryType getEntryType() {
        return entryType;
    }

    public long getSignedAmountCents() {
        return signedAmountCents;
    }

    public long getBalanceAfterCents() {
        return balanceAfterCents;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
