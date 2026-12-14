package com.portfolio.wallet;

import com.portfolio.wallet.dto.CreateTransferRequest;
import com.portfolio.wallet.dto.CreateWalletRequest;
import com.portfolio.wallet.dto.TransferResponse;
import com.portfolio.wallet.dto.WalletResponse;
import com.portfolio.wallet.repository.LedgerEntryRepository;
import com.portfolio.wallet.repository.TransferRepository;
import com.portfolio.wallet.repository.WalletRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

abstract class AbstractWalletConcurrencyIntegrationTest {

    @Autowired
    protected TestRestTemplate restTemplate;

    @Autowired
    protected LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    protected TransferRepository transferRepository;

    @Autowired
    protected WalletRepository walletRepository;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    protected DataSource dataSource;

    protected abstract String expectedDatabaseProductName();

    @BeforeEach
    void cleanDatabase() {
        ledgerEntryRepository.deleteAll();
        transferRepository.deleteAll();
        walletRepository.deleteAll();
    }

    @Test
    void shouldRunAgainstExpectedDatabaseEngine() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getDatabaseProductName())
                    .isEqualToIgnoringCase(expectedDatabaseProductName());
        }
    }

    @Test
    void shouldPreventNegativeBalanceUnderConcurrentWithdrawals() throws Exception {
        long sourceId = createWallet("Source", "USD", 5_000L);
        long targetId = createWallet("Target", "USD", 0L);

        int threads = 20;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final String key = "race-overdraft-" + i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return postTransferRaw(key, sourceId, targetId, 1_000L).getStatusCode().value();
                }));
            }

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(15, TimeUnit.SECONDS));
            }

            long createdCount = statuses.stream().filter(s -> s == HttpStatus.CREATED.value()).count();
            long rejectedCount = statuses.stream().filter(s -> s == HttpStatus.UNPROCESSABLE_ENTITY.value()).count();

            assertThat(createdCount).isEqualTo(5);
            assertThat(rejectedCount).isEqualTo(15);

            WalletResponse source = restTemplate.getForObject("/api/v1/wallets/{id}", WalletResponse.class, sourceId);
            WalletResponse target = restTemplate.getForObject("/api/v1/wallets/{id}", WalletResponse.class, targetId);

            assertThat(source.balanceCents()).isZero();
            assertThat(target.balanceCents()).isEqualTo(5_000L);
            assertThat(source.balanceCents() + target.balanceCents()).isEqualTo(5_000L);
            assertThat(ledgerEntryRepository.sumSignedAmountByWalletId(sourceId)).isEqualTo(source.balanceCents());
            assertThat(ledgerEntryRepository.sumSignedAmountByWalletId(targetId)).isEqualTo(target.balanceCents());
            assertThat(ledgerEntryRepository.sumAllTransferEntries()).isZero();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void shouldConserveTotalBalanceWithoutDeadlockInCrossTransfers() throws Exception {
        long walletA = createWallet("Wallet A", "USD", 100_000L);
        long walletB = createWallet("Wallet B", "USD", 100_000L);

        int transfersPerDirection = 15;
        int totalTasks = transfersPerDirection * 2;
        CountDownLatch ready = new CountDownLatch(totalTasks);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(totalTasks);

        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < transfersPerDirection; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return postTransferRaw("cross-ab-" + idx, walletA, walletB, 250L).getStatusCode().value();
                }));
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return postTransferRaw("cross-ba-" + idx, walletB, walletA, 150L).getStatusCode().value();
                }));
            }

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            for (Future<Integer> future : futures) {
                assertThat(future.get(20, TimeUnit.SECONDS)).isEqualTo(HttpStatus.CREATED.value());
            }

            WalletResponse a = restTemplate.getForObject("/api/v1/wallets/{id}", WalletResponse.class, walletA);
            WalletResponse b = restTemplate.getForObject("/api/v1/wallets/{id}", WalletResponse.class, walletB);

            assertThat(a.balanceCents()).isEqualTo(98_500L);
            assertThat(b.balanceCents()).isEqualTo(101_500L);
            assertThat(a.balanceCents() + b.balanceCents()).isEqualTo(200_000L);
            assertThat(ledgerEntryRepository.sumSignedAmountByWalletId(walletA)).isEqualTo(a.balanceCents());
            assertThat(ledgerEntryRepository.sumSignedAmountByWalletId(walletB)).isEqualTo(b.balanceCents());
            assertThat(ledgerEntryRepository.sumAllTransferEntries()).isZero();
            assertThat(transferRepository.count()).isEqualTo(totalTasks);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void shouldDeduplicateConcurrentRequestsWithSameIdempotencyKey() throws Exception {
        long sourceId = createWallet("Alice", "USD", 10_000L);
        long targetId = createWallet("Bob", "USD", 0L);

        int threads = 10;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);

        try {
            List<Future<ResponseEntity<TransferResponse>>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<ResponseEntity<TransferResponse>> task = () -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return postTransfer("shared-idem-key", sourceId, targetId, 1_200L);
                };
                futures.add(pool.submit(task));
            }

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<ResponseEntity<TransferResponse>> responses = new ArrayList<>();
            for (Future<ResponseEntity<TransferResponse>> future : futures) {
                responses.add(future.get(15, TimeUnit.SECONDS));
            }

            assertThat(responses).allSatisfy(r -> assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CREATED));
            Set<Long> transferIds = responses.stream()
                    .map(r -> r.getBody().id())
                    .collect(Collectors.toSet());
            assertThat(transferIds).hasSize(1);
            assertThat(transferRepository.count()).isEqualTo(1);

            WalletResponse source = restTemplate.getForObject("/api/v1/wallets/{id}", WalletResponse.class, sourceId);
            WalletResponse target = restTemplate.getForObject("/api/v1/wallets/{id}", WalletResponse.class, targetId);
            assertThat(source.balanceCents()).isEqualTo(8_800L);
            assertThat(target.balanceCents()).isEqualTo(1_200L);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void shouldReplayConcurrentSameIdempotencyKeyWhenBalanceCoversOnlyOnce() throws Exception {
        long sourceId = createWallet("ExactBalanceSource", "USD", 1_000L);
        long targetId = createWallet("ExactBalanceTarget", "USD", 0L);

        int threads = 10;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);

        try {
            List<Future<ResponseEntity<TransferResponse>>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return postTransfer("exact-balance-idem", sourceId, targetId, 1_000L);
                }));
            }

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<ResponseEntity<TransferResponse>> responses = new ArrayList<>();
            for (Future<ResponseEntity<TransferResponse>> future : futures) {
                responses.add(future.get(15, TimeUnit.SECONDS));
            }

            assertThat(responses).allSatisfy(r -> assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CREATED));
            Set<Long> transferIds = responses.stream().map(r -> r.getBody().id()).collect(Collectors.toSet());
            assertThat(transferIds).hasSize(1);
            assertThat(transferRepository.count()).isEqualTo(1);

            WalletResponse source = restTemplate.getForObject("/api/v1/wallets/{id}", WalletResponse.class, sourceId);
            WalletResponse target = restTemplate.getForObject("/api/v1/wallets/{id}", WalletResponse.class, targetId);
            assertThat(source.balanceCents()).isZero();
            assertThat(target.balanceCents()).isEqualTo(1_000L);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void shouldReturn409WhenIdempotencyKeyIsReusedWithDifferentPayload() throws Exception {
        long sourceId = createWallet("ConflictSource", "USD", 10_000L);
        long targetId = createWallet("ConflictTarget", "USD", 0L);

        ResponseEntity<TransferResponse> created = postTransfer("conflict-idem-key", sourceId, targetId, 1_000L);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<String> conflict = postTransferRaw("conflict-idem-key", sourceId, targetId, 2_000L);
        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(conflict.getBody()).contains("Idempotency Key Conflict");

        assertThat(transferRepository.count()).isEqualTo(1);
        WalletResponse source = restTemplate.getForObject("/api/v1/wallets/{id}", WalletResponse.class, sourceId);
        WalletResponse target = restTemplate.getForObject("/api/v1/wallets/{id}", WalletResponse.class, targetId);
        assertThat(source.balanceCents()).isEqualTo(9_000L);
        assertThat(target.balanceCents()).isEqualTo(1_000L);
    }

    @Test
    void shouldReturn409ForConflictingPayloadsUnderConcurrentSameIdempotencyKey() throws Exception {
        long sourceId = createWallet("ConcurrentConflictSource", "USD", 10_000L);
        long targetId = createWallet("ConcurrentConflictTarget", "USD", 0L);

        int threadsPerVariant = 5;
        int totalThreads = threadsPerVariant * 2;
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);

        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < threadsPerVariant; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return postTransferRaw("concurrent-conflict-key", sourceId, targetId, 1_000L)
                            .getStatusCode().value();
                }));
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return postTransferRaw("concurrent-conflict-key", sourceId, targetId, 2_000L)
                            .getStatusCode().value();
                }));
            }

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(15, TimeUnit.SECONDS));
            }

            long createdCount = statuses.stream().filter(s -> s == HttpStatus.CREATED.value()).count();
            long conflictCount = statuses.stream().filter(s -> s == HttpStatus.CONFLICT.value()).count();

            assertThat(createdCount).isEqualTo(threadsPerVariant);
            assertThat(conflictCount).isEqualTo(threadsPerVariant);
            assertThat(transferRepository.count()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void shouldEnforceDatabaseCheckConstraintAgainstNegativeBalance() {
        long walletId = createWallet("GuardWallet", "USD", 500L);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE wallets SET balance_cents = -1 WHERE id = ?", walletId))
                .isInstanceOf(DataIntegrityViolationException.class);

        WalletResponse unchanged = restTemplate.getForObject("/api/v1/wallets/{id}", WalletResponse.class, walletId);
        assertThat(unchanged.balanceCents()).isEqualTo(500L);
    }

    private long createWallet(String owner, String currency, long initialCents) {
        ResponseEntity<WalletResponse> response = restTemplate.postForEntity(
                "/api/v1/wallets",
                new CreateWalletRequest(owner, currency, initialCents),
                WalletResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return response.getBody().id();
    }

    private ResponseEntity<String> postTransferRaw(String key, long sourceId, long targetId, long amountCents) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        HttpEntity<CreateTransferRequest> entity = new HttpEntity<>(
                new CreateTransferRequest(sourceId, targetId, amountCents, "Concurrent test"), headers);
        return restTemplate.postForEntity("/api/v1/transfers", entity, String.class);
    }

    private ResponseEntity<TransferResponse> postTransfer(String key, long sourceId, long targetId, long amountCents) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        HttpEntity<CreateTransferRequest> entity = new HttpEntity<>(
                new CreateTransferRequest(sourceId, targetId, amountCents, "Concurrent test"), headers);
        return restTemplate.postForEntity("/api/v1/transfers", entity, TransferResponse.class);
    }
}
