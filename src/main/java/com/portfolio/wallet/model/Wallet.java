package com.portfolio.wallet.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "wallets")
public class Wallet {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_name", nullable = false, length = 120)
    private String ownerName;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "balance_cents", nullable = false)
    private long balanceCents;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected Wallet() {
    }

    public Wallet(String ownerName, String currency, long balanceCents, Instant createdAt) {
        if (balanceCents < 0) {
            throw new IllegalArgumentException("Initial balance cannot be negative");
        }
        this.ownerName = ownerName;
        this.currency = currency;
        this.balanceCents = balanceCents;
        this.createdAt = createdAt;
    }

    public void debit(long amountCents) {
        if (amountCents <= 0) {
            throw new IllegalArgumentException("Debit amount must be positive");
        }
        if (this.balanceCents < amountCents) {
            throw new IllegalStateException("Insufficient balance");
        }
        this.balanceCents = Math.subtractExact(this.balanceCents, amountCents);
    }

    public void credit(long amountCents) {
        if (amountCents <= 0) {
            throw new IllegalArgumentException("Credit amount must be positive");
        }
        this.balanceCents = Math.addExact(this.balanceCents, amountCents);
    }

    public Long getId() {
        return id;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public String getCurrency() {
        return currency;
    }

    public long getBalanceCents() {
        return balanceCents;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public long getVersion() {
        return version;
    }
}
