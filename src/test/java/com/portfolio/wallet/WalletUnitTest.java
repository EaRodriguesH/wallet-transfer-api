package com.portfolio.wallet;

import com.portfolio.wallet.dto.CreateTransferRequest;
import com.portfolio.wallet.model.Wallet;
import com.portfolio.wallet.service.RequestHasher;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WalletUnitTest {

    @Test
    void shouldRejectNegativeInitialBalance() {
        assertThatThrownBy(() -> new Wallet("Alice", "USD", -1L, Instant.now()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("negative");
    }

    @Test
    void shouldDebitAndCreditUsingExactIntegerCents() {
        Wallet wallet = new Wallet("Alice", "USD", 1_000L, Instant.now());
        wallet.debit(350L);
        wallet.credit(125L);

        assertThat(wallet.getBalanceCents()).isEqualTo(775L);
    }

    @Test
    void shouldRejectDebitExceedingBalance() {
        Wallet wallet = new Wallet("Alice", "USD", 500L, Instant.now());

        assertThatThrownBy(() -> wallet.debit(501L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Insufficient");
        assertThat(wallet.getBalanceCents()).isEqualTo(500L);
    }

    @Test
    void shouldDetectOverflowOnCredit() {
        Wallet wallet = new Wallet("Alice", "USD", Long.MAX_VALUE - 5L, Instant.now());

        assertThatThrownBy(() -> wallet.credit(10L))
                .isInstanceOf(ArithmeticException.class);
    }

    @Test
    void shouldProduceDeterministicRequestHashAndDetectPayloadChange() {
        CreateTransferRequest first = new CreateTransferRequest(1L, 2L, 500L, "Invoice #42");
        CreateTransferRequest identical = new CreateTransferRequest(1L, 2L, 500L, "  Invoice #42  ");
        CreateTransferRequest differentAmount = new CreateTransferRequest(1L, 2L, 501L, "Invoice #42");

        assertThat(RequestHasher.sha256(first)).isEqualTo(RequestHasher.sha256(identical));
        assertThat(RequestHasher.sha256(first)).isNotEqualTo(RequestHasher.sha256(differentAmount));
    }
}
