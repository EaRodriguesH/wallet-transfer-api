package com.portfolio.wallet;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.portfolio.wallet.repository.LedgerEntryRepository;
import com.portfolio.wallet.repository.TransferRepository;
import com.portfolio.wallet.repository.WalletRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class WalletTransferIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private TransferRepository transferRepository;

    @Autowired
    private WalletRepository walletRepository;

    @BeforeEach
    void cleanDatabase() {
        ledgerEntryRepository.deleteAll();
        transferRepository.deleteAll();
        walletRepository.deleteAll();
    }

    @Test
    void shouldExecuteDoubleEntryTransferAndUpdateBalances() throws Exception {
        long aliceId = createWallet("Alice", "USD", 10_000L);
        long bobId = createWallet("Bob", "USD", 2_500L);

        String body = """
                {
                  "sourceWalletId": %d,
                  "targetWalletId": %d,
                  "amountCents": 3750,
                  "description": "Consulting fee"
                }
                """.formatted(aliceId, bobId);

        MvcResult result = mockMvc.perform(post("/api/v1/transfers")
                        .header("Idempotency-Key", "tx-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andExpect(jsonPath("$.amountCents").value(3750))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.entries", hasSize(2)))
                .andExpect(jsonPath("$.entries[0].entryType").value("DEBIT"))
                .andExpect(jsonPath("$.entries[0].signedAmountCents").value(-3750))
                .andExpect(jsonPath("$.entries[0].balanceAfterCents").value(6250))
                .andExpect(jsonPath("$.entries[1].entryType").value("CREDIT"))
                .andExpect(jsonPath("$.entries[1].signedAmountCents").value(3750))
                .andExpect(jsonPath("$.entries[1].balanceAfterCents").value(6250))
                .andReturn();

        long transferId = objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(get("/api/v1/wallets/{id}", aliceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceCents").value(6250));

        mockMvc.perform(get("/api/v1/wallets/{id}", bobId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceCents").value(6250));

        mockMvc.perform(get("/api/v1/transfers/{id}", transferId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(transferId))
                .andExpect(jsonPath("$.entries", hasSize(2)));

        mockMvc.perform(get("/api/v1/wallets/{id}/ledger", aliceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.totalElements").value(2));

        assertThat(ledgerEntryRepository.sumAllTransferEntries()).isZero();
        assertThat(ledgerEntryRepository.sumSignedAmountByWalletId(aliceId)).isEqualTo(6250L);
        assertThat(ledgerEntryRepository.sumSignedAmountByWalletId(bobId)).isEqualTo(6250L);
    }

    @Test
    void shouldReplaySameResultForDuplicateIdempotencyKey() throws Exception {
        long aliceId = createWallet("Alice", "BRL", 5_000L);
        long bobId = createWallet("Bob", "BRL", 1_000L);

        String body = """
                {
                  "sourceWalletId": %d,
                  "targetWalletId": %d,
                  "amountCents": 1500,
                  "description": "Order #10"
                }
                """.formatted(aliceId, bobId);

        MvcResult first = mockMvc.perform(post("/api/v1/transfers")
                        .header("Idempotency-Key", "idem-repeat-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andReturn();

        MvcResult replay = mockMvc.perform(post("/api/v1/transfers")
                        .header("Idempotency-Key", "idem-repeat-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andReturn();

        JsonNode firstJson = objectMapper.readTree(first.getResponse().getContentAsString());
        JsonNode replayJson = objectMapper.readTree(replay.getResponse().getContentAsString());
        assertThat(replayJson.get("id").asLong()).isEqualTo(firstJson.get("id").asLong());

        mockMvc.perform(get("/api/v1/wallets/{id}", aliceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceCents").value(3500));
        mockMvc.perform(get("/api/v1/wallets/{id}", bobId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceCents").value(2500));
    }

    @Test
    void shouldRejectIdempotencyKeyReusedWithDifferentBody() throws Exception {
        long aliceId = createWallet("Alice", "USD", 5_000L);
        long bobId = createWallet("Bob", "USD", 0L);

        String firstBody = """
                {
                  "sourceWalletId": %d,
                  "targetWalletId": %d,
                  "amountCents": 1000
                }
                """.formatted(aliceId, bobId);

        String mutatedBody = """
                {
                  "sourceWalletId": %d,
                  "targetWalletId": %d,
                  "amountCents": 2000
                }
                """.formatted(aliceId, bobId);

        mockMvc.perform(post("/api/v1/transfers")
                        .header("Idempotency-Key", "idem-conflict-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(firstBody))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/transfers")
                        .header("Idempotency-Key", "idem-conflict-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mutatedBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Idempotency Key Conflict"));

        mockMvc.perform(get("/api/v1/wallets/{id}", aliceId))
                .andExpect(jsonPath("$.balanceCents").value(4000));
    }

    @Test
    void shouldRejectInsufficientBalanceWithoutMutatingState() throws Exception {
        long aliceId = createWallet("Alice", "USD", 500L);
        long bobId = createWallet("Bob", "USD", 100L);

        String body = """
                {
                  "sourceWalletId": %d,
                  "targetWalletId": %d,
                  "amountCents": 501
                }
                """.formatted(aliceId, bobId);

        mockMvc.perform(post("/api/v1/transfers")
                        .header("Idempotency-Key", "tx-overdraft")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.title").value("Insufficient Balance"));

        mockMvc.perform(get("/api/v1/wallets/{id}", aliceId))
                .andExpect(jsonPath("$.balanceCents").value(500));
        assertThat(transferRepository.count()).isZero();
    }

    @Test
    void shouldRejectSameWalletAndCurrencyMismatch() throws Exception {
        long usdWallet = createWallet("Alice", "USD", 1_000L);
        long brlWallet = createWallet("Bob", "BRL", 1_000L);

        String selfBody = """
                {"sourceWalletId": %d, "targetWalletId": %d, "amountCents": 100}
                """.formatted(usdWallet, usdWallet);

        mockMvc.perform(post("/api/v1/transfers")
                        .header("Idempotency-Key", "tx-self")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(selfBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid Request"));

        String mismatchBody = """
                {"sourceWalletId": %d, "targetWalletId": %d, "amountCents": 100}
                """.formatted(usdWallet, brlWallet);

        mockMvc.perform(post("/api/v1/transfers")
                        .header("Idempotency-Key", "tx-fx")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mismatchBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Currency mismatch")));
    }

    @Test
    void shouldValidateWalletCreationAndTrimOwnerNameBeforeValidation() throws Exception {
        mockMvc.perform(post("/api/v1/wallets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ownerName": "  a  ", "currency": "USD", "initialBalanceCents": 100}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.ownerName").exists());

        mockMvc.perform(post("/api/v1/wallets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ownerName": "Alice", "currency": "ZZZ", "initialBalanceCents": 100}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid Request"));
    }

    @Test
    void shouldReturnProblemDetailForClientErrorsInsteadOf500() throws Exception {
        mockMvc.perform(post("/api/v1/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sourceWalletId": 1, "targetWalletId": 2, "amountCents": 100}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Missing Required Header"));

        mockMvc.perform(post("/api/v1/wallets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Malformed Request"));

        mockMvc.perform(delete("/api/v1/wallets"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405));

        mockMvc.perform(post("/api/v1/wallets")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("plain"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415));

        mockMvc.perform(get("/api/v1/wallets/not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid Parameter"));

        mockMvc.perform(get("/api/v1/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        // Reject float/string coercion for integer cent fields and pseudo-currency XXX
        mockMvc.perform(post("/api/v1/wallets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ownerName": "Alice", "currency": "USD", "initialBalanceCents": 10.9}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Malformed Request"));

        mockMvc.perform(post("/api/v1/wallets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ownerName": "Alice", "currency": "USD", "initialBalanceCents": "5"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Malformed Request"));

        mockMvc.perform(post("/api/v1/wallets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ownerName": "Alice", "currency": "XXX", "initialBalanceCents": 100}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid Request"));

        mockMvc.perform(post("/api/v1/wallets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ownerName": "Alice", "currency": "XTS", "initialBalanceCents": 100}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid Request"));

        mockMvc.perform(post("/api/v1/wallets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ownerName": "Caribbean User", "currency": "XCD", "initialBalanceCents": 100}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.currency").value("XCD"));

        long walletId = createWallet("PagedUser", "USD", 500L);
        mockMvc.perform(get("/api/v1/wallets/{id}/ledger", walletId)
                        .param("page", "2147483647")
                        .param("size", "100"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid Request"));
    }

    private long createWallet(String ownerName, String currency, long initialBalanceCents) throws Exception {
        String body = """
                {
                  "ownerName": "%s",
                  "currency": "%s",
                  "initialBalanceCents": %d
                }
                """.formatted(ownerName, currency, initialBalanceCents);

        MvcResult result = mockMvc.perform(post("/api/v1/wallets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();

        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }
}
