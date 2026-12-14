# Wallet Transfer API

> [Versão em Português](#português) | [English Version](#english)

---

<a id="português"></a>
## Português

API REST em Java 21 + Spring Boot 3.5 para carteiras digitais e transferências com **razão contábil em partida dobrada**, valores em **centavos inteiros** (`long`, sem ponto flutuante), **chave de idempotência** (`Idempotency-Key`) e proteção contra **saldo negativo, corrida e deadlock**.

### O que o código implementa

- **Dinheiro em centavos inteiros (`long`)**: evita erros de arredondamento binário e usa `Math.addExact` / `Math.subtractExact` para detectar overflow.
- **Partida dobrada (ledger)**: cada transferência grava exatamente dois lançamentos (`DEBIT` com valor negativo na origem e `CREDIT` com valor positivo no destino) vinculados ao `transferId`, cuja soma algébrica é sempre `0`.
- **Idempotência (`Idempotency-Key`)**:
  - Repetir a requisição com a mesma chave e o mesmo corpo devolve o mesmo resultado (`201 Created` com cabeçalho `Idempotency-Replayed: true`) sem debitar novamente.
  - Reutilizar a mesma chave com corpo diferente (comparado via SHA-256 canônico) retorna `409 Conflict` em formato `ProblemDetail`.
  - Requisições simultâneas com a mesma chave são deduplicadas pela restrição única no banco (`uq_transfers_idempotency_key`) com resolução fora da transação que sofreu rollback.
- **Proteção contra corrida e deadlock**:
  - As duas carteiras envolvidas são bloqueadas com `PESSIMISTIC_WRITE` em **ordem determinística de ID** (`min(source, target)` antes de `max(source, target)`), eliminando deadlock em transferências cruzadas (`A -> B` e `B -> A` simultâneas).
  - O schema Flyway impõe `CHECK (balance_cents >= 0)` como segunda linha de defesa contra saldo negativo.
- **Erros padronizados**: respostas `400`, `404`, `405`, `409`, `415`, `422` e `500` em RFC 7807 (`ProblemDetail`) via `ResponseEntityExceptionHandler`.

### Endpoints

| Método | Caminho | Descrição |
|---|---|---|
| `POST` | `/api/v1/wallets` | Cria uma carteira com moeda ISO-4217 e saldo inicial em centavos |
| `GET` | `/api/v1/wallets/{id}` | Consulta dados e saldo atual de uma carteira |
| `GET` | `/api/v1/wallets/{id}/ledger?page=0&size=20` | Lista os lançamentos contábeis da carteira (paginado) |
| `POST` | `/api/v1/transfers` | Executa transferência (exige cabeçalho `Idempotency-Key`) |
| `GET` | `/api/v1/transfers/{id}` | Consulta transferência e seus 2 lançamentos de partida dobrada |

### Como rodar e testar

**Pré-requisitos:** Java 21 (o Maven Wrapper está incluído). **Docker** é opcional — necessário apenas para rodar os testes de concorrência contra PostgreSQL real via Testcontainers (`*IT`).

**Linux / macOS:**
```bash
# Suíte completa: unitários + integração/concorrência em H2 + PostgreSQL real (requer Docker)
./mvnw -B clean verify

# Sem Docker: unitários + integração/concorrência em H2 (pula os *IT do Postgres)
./mvnw -B test
# ou para empacotar sem rodar os *IT:
./mvnw -B clean verify -DskipITs

# Subir a API localmente (H2 em memória)
./mvnw spring-boot:run
```

**Windows (PowerShell 5.1+):**
```powershell
# Suíte completa: unitários + integração/concorrência em H2 + PostgreSQL real (requer Docker)
.\mvnw.cmd -B clean verify

# Sem Docker: unitários + integração/concorrência em H2 (pula os *IT do Postgres)
.\mvnw.cmd -B test
# ou para empacotar sem rodar os *IT:
.\mvnw.cmd -B clean verify -DskipITs

# Subir a API localmente (H2 em memória)
.\mvnw.cmd spring-boot:run
```

### Exemplos rápidos (Windows PowerShell 5.1+)

```powershell
# 1. Criar duas carteiras (USD)
$alice = Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/wallets" `
  -ContentType "application/json" `
  -Body '{"ownerName":"Alice","currency":"USD","initialBalanceCents":10000}'

$bob = Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/wallets" `
  -ContentType "application/json" `
  -Body '{"ownerName":"Bob","currency":"USD","initialBalanceCents":2500}'

# 2. Transferir 3750 centavos ($37.50) com Idempotency-Key
$txBody = "{`"sourceWalletId`":$($alice.id),`"targetWalletId`":$($bob.id),`"amountCents`":3750,`"description`":`"Invoice #1`"}"
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/transfers" `
  -Headers @{ "Idempotency-Key" = "demo-tx-001" } `
  -ContentType "application/json" `
  -Body $txBody

# 3. Repetir com a mesma chave (devolve o mesmo ID, sem novo débito)
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/transfers" `
  -Headers @{ "Idempotency-Key" = "demo-tx-001" } `
  -ContentType "application/json" `
  -Body $txBody

# 4. Consultar saldo e razão contábil de Alice
Invoke-RestMethod -Uri "http://localhost:8080/api/v1/wallets/$($alice.id)"
Invoke-RestMethod -Uri "http://localhost:8080/api/v1/wallets/$($alice.id)/ledger"
```

### Exemplos rápidos (Linux / macOS `curl`)

```bash
curl -s -X POST http://localhost:8080/api/v1/wallets \
  -H "Content-Type: application/json" \
  -d '{"ownerName":"Alice","currency":"USD","initialBalanceCents":10000}'

curl -s -X POST http://localhost:8080/api/v1/wallets \
  -H "Content-Type: application/json" \
  -d '{"ownerName":"Bob","currency":"USD","initialBalanceCents":2500}'

curl -i -X POST http://localhost:8080/api/v1/transfers \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: demo-tx-001" \
  -d '{"sourceWalletId":1,"targetWalletId":2,"amountCents":3750,"description":"Invoice #1"}'
```

### Decisões técnicas e limitações

- **Banco em memória (H2 + Flyway) e validação em PostgreSQL real (Testcontainers)**: a execução local padrão usa H2 em memória para rodar e testar sem infraestrutura externa (dados são perdidos ao encerrar o processo). Os mesmos cenários de concorrência, deadlock, idempotência e constraint `CHECK (balance_cents >= 0)` também rodam contra PostgreSQL 16 real via Testcontainers (`WalletConcurrencyPostgresIT`) durante `clean verify`.
- **Sem autenticação/autorização**: endpoints são abertos para facilitar demonstração e testes locais.
- **Retenção de chaves de idempotência**: as chaves ficam gravadas na tabela `transfers` sem expiração automática (TTL) nem limpeza em segundo plano.
- **Escopo de moeda única por transferência**: aceita apenas moedas ISO-4217 padrão de 2 casas decimais (ex.: `USD`, `BRL`, `EUR`; rejeita pseudo-moedas como `XXX` e moedas sem centavos); transferências exigem mesma moeda na origem e no destino (sem conversão cambial).
- **Sem estorno ou depósito posterior**: apenas saldo inicial na criação da carteira e transferências entre carteiras.

---

<a id="english"></a>
## English

REST API in Java 21 + Spring Boot 3.5 for digital wallets and transfers with **double-entry ledger**, **integer-cent monetary amounts** (`long`, no floating point), **idempotency keys** (`Idempotency-Key`), and protection against **negative balances, race conditions, and deadlocks**.

### What the code implements

- **Integer cents (`long`)**: avoids binary floating-point rounding drift and uses `Math.addExact` / `Math.subtractExact` to guard against overflow.
- **Double-entry ledger**: every transfer persists two entries (`DEBIT` with a negative signed amount on the source wallet and `CREDIT` with a positive signed amount on the target wallet) linked to `transferId`, always summing to `0`.
- **Idempotency (`Idempotency-Key`)**:
  - Replaying a request with the same key and identical payload returns the original result (`201 Created` with `Idempotency-Replayed: true`) without debiting twice.
  - Reusing the same key with a different payload (checked via canonical SHA-256 hash) returns `409 Conflict` as `ProblemDetail`.
  - Concurrent requests sharing the same key are deduplicated by a database unique constraint (`uq_transfers_idempotency_key`) and resolved outside the rolled-back transaction.
- **Concurrency and deadlock protection**:
  - Both participating wallets are locked with `PESSIMISTIC_WRITE` in **deterministic ID order** (`min(source, target)` before `max(source, target)`), preventing deadlocks during simultaneous cross-transfers (`A -> B` and `B -> A`).
  - The Flyway schema enforces `CHECK (balance_cents >= 0)` as a database-level guard against overdrafts.
- **Standardized errors**: `400`, `404`, `405`, `409`, `415`, `422`, and `500` responses follow RFC 7807 (`ProblemDetail`) via `ResponseEntityExceptionHandler`.

### Endpoints

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/v1/wallets` | Create a wallet with an ISO-4217 currency and initial balance in cents |
| `GET` | `/api/v1/wallets/{id}` | Retrieve wallet details and current balance |
| `GET` | `/api/v1/wallets/{id}/ledger?page=0&size=20` | List wallet ledger entries (paginated) |
| `POST` | `/api/v1/transfers` | Execute a transfer (requires `Idempotency-Key` header) |
| `GET` | `/api/v1/transfers/{id}` | Retrieve a transfer and its two double-entry ledger rows |

### How to run and test

**Prerequisites:** Java 21 (Maven Wrapper is included). **Docker** is optional — required only to run the real PostgreSQL concurrency tests via Testcontainers (`*IT`).

**Linux / macOS:**
```bash
# Full suite: unit + H2 integration/concurrency + real PostgreSQL via Testcontainers (requires Docker)
./mvnw -B clean verify

# Without Docker: unit + H2 integration/concurrency tests (skips Postgres *IT)
./mvnw -B test
# or package without running *IT:
./mvnw -B clean verify -DskipITs

# Run the API locally (in-memory H2)
./mvnw spring-boot:run
```

**Windows (PowerShell 5.1+):**
```powershell
# Full suite: unit + H2 integration/concurrency + real PostgreSQL via Testcontainers (requires Docker)
.\mvnw.cmd -B clean verify

# Without Docker: unit + H2 integration/concurrency tests (skips Postgres *IT)
.\mvnw.cmd -B test
# or package without running *IT:
.\mvnw.cmd -B clean verify -DskipITs

# Run the API locally (in-memory H2)
.\mvnw.cmd spring-boot:run
```

### Quick examples (Windows PowerShell 5.1+)

```powershell
# 1. Create two USD wallets
$alice = Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/wallets" `
  -ContentType "application/json" `
  -Body '{"ownerName":"Alice","currency":"USD","initialBalanceCents":10000}'

$bob = Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/wallets" `
  -ContentType "application/json" `
  -Body '{"ownerName":"Bob","currency":"USD","initialBalanceCents":2500}'

# 2. Transfer 3750 cents ($37.50) with Idempotency-Key
$txBody = "{`"sourceWalletId`":$($alice.id),`"targetWalletId`":$($bob.id),`"amountCents`":3750,`"description`":`"Invoice #1`"}"
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/transfers" `
  -Headers @{ "Idempotency-Key" = "demo-tx-001" } `
  -ContentType "application/json" `
  -Body $txBody

# 3. Replay with the same key (returns the same ID without debiting again)
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/transfers" `
  -Headers @{ "Idempotency-Key" = "demo-tx-001" } `
  -ContentType "application/json" `
  -Body $txBody

# 4. Check Alice's balance and ledger
Invoke-RestMethod -Uri "http://localhost:8080/api/v1/wallets/$($alice.id)"
Invoke-RestMethod -Uri "http://localhost:8080/api/v1/wallets/$($alice.id)/ledger"
```

### Quick examples (Linux / macOS `curl`)

```bash
curl -s -X POST http://localhost:8080/api/v1/wallets \
  -H "Content-Type: application/json" \
  -d '{"ownerName":"Alice","currency":"USD","initialBalanceCents":10000}'

curl -s -X POST http://localhost:8080/api/v1/wallets \
  -H "Content-Type: application/json" \
  -d '{"ownerName":"Bob","currency":"USD","initialBalanceCents":2500}'

curl -i -X POST http://localhost:8080/api/v1/transfers \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: demo-tx-001" \
  -d '{"sourceWalletId":1,"targetWalletId":2,"amountCents":3750,"description":"Invoice #1"}'
```

### Technical decisions and limitations

- **In-memory database (H2 + Flyway) and real PostgreSQL verification (Testcontainers)**: default local execution uses in-memory H2 so the API and core tests run without external infrastructure (data is lost on shutdown). The same concurrency, deadlock, idempotency, and `CHECK (balance_cents >= 0)` scenarios are also verified against real PostgreSQL 16 via Testcontainers (`WalletConcurrencyPostgresIT`) during `clean verify`.
- **No authentication/authorization**: endpoints are open for local demonstration and testing.
- **Idempotency key retention**: keys are stored in the `transfers` table without automatic TTL expiration or background pruning.
- **Same-currency transfers only**: accepts standard 2-decimal ISO-4217 currencies (e.g., `USD`, `BRL`, `EUR`; rejects pseudo-currencies such as `XXX` and zero-decimal currencies); source and target wallets must share the same currency (no FX conversion).
- **No refunds or subsequent deposits**: only initial wallet funding and wallet-to-wallet transfers are implemented.
