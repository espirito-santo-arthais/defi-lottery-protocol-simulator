# 04 - Persistence & Double-Entry Audit Ledger

## 1. Purpose and Separation of Concerns

> **Status — persistence design (planned):** This document specifies the intended PostgreSQL/JPA implementation. The current demonstrator uses only in-memory adapters; its `pom.xml` has no PostgreSQL/JPA dependencies, and it has no migrations or persistent adapters yet.

The persistence layer (`systems.arthais.lottery.adapters.out.persistence`) uses **PostgreSQL** with **Spring Data JPA/Hibernate** and versioned SQL schema migrations. This provides native fixed-precision monetary columns, transactional row locking, relational constraints, and database-enforced ledger immutability while keeping the accounting rules explicit and testable.

Hibernate maps monetary values to PostgreSQL `NUMERIC(28, 8)` columns. Keep `spring.jpa.hibernate.ddl-auto=validate`: schema evolution belongs to migrations, not runtime auto-generation. Flyway is the primary migration runner. If it is unavailable in a restricted build environment, Spring SQL initialization can use a maintained `schema.sql` fallback; enable only one initialization path at a time and keep both schemas in parity.

### Core Architectural Segregation

As established in [01 - Architecture Overview](./01-architecture-overview.md) and [03 - Ports & Deterministic Mocks](./03-ports-and-mocks.md), persistence is strictly partitioned into two distinct subsystems:

1. **Immutable Double-Entry Audit Ledger (`LedgerPort`)**
   - Append-only accounting journal storing balanced `DEBIT` and `CREDIT` legs (`LedgerEntry`) with a verifiable hash chain.
   - Enforces **Invariant 2** (Double-Entry Zero-Sum per `transactionId` and per token symbol) and **Invariant 3** (SHA-256 Hash-Chain Integrity).
   - Never updated or deleted; any historical modification breaks hash verification.
2. **Operational State & Idempotency Store (`RoundRepositoryPort`, `TicketRepositoryPort`, `IdempotencyPort`)**
   - Stores mutable round lifecycle snapshots (`OPEN -> LOCKED -> DRAWING -> SETTLED`), player tickets, and deduplication records for inbound commands (`placeBet`, `openRound`, `settleRound`).
   - Prevents operational state mutations from polluting or rewriting the immutable audit ledger.

---

## 2. PostgreSQL Runtime Configuration & Precision Rules

### 2.1 Local PostgreSQL Settings

Run against a locally installed PostgreSQL service; no container or external network service is required. Configure the JDBC URL and credentials through process environment variables rather than committing local secrets. For example:

```properties
spring.datasource.url=${LOTTERY_DATABASE_URL:jdbc:postgresql://localhost:5432/lottery_sim}
spring.datasource.username=${LOTTERY_DATABASE_USERNAME}
spring.datasource.password=${LOTTERY_DATABASE_PASSWORD}
spring.jpa.hibernate.ddl-auto=validate
spring.sql.init.mode=never
```

The SQL initialization mode stays disabled when Flyway owns migrations. For the documented fallback only, set `spring.sql.init.mode=always`, disable Flyway, and set `spring.sql.init.separator=@@`; use `@@` as the statement terminator in `schema.sql` so the PostgreSQL trigger function's internal semicolons are preserved.

### 2.2 Exact Decimal & Timestamp Storage (`SCALE = 8`)

Use PostgreSQL `NUMERIC(28, 8)` for all persisted token amounts; do not use floating-point database types. Therefore:

- JPA maps `BigDecimal` amounts to `NUMERIC(28, 8)` and validates scale 8 at the domain boundary; database constraints reject values outside the supported range.
- Timestamps use `TIMESTAMPTZ` and are sourced exclusively from the injected `java.time.Clock`.
- `TicketCombination` values use zero-padded ascending canonical CSV strings (e.g., `"04,12,23,37,45,58"`).
- `RoundId` and `TicketId` use deterministic positive monotonic `BIGINT` identifiers starting at `1`.

---

## 3. Relational Schema (`src/main/resources/db/migration/V1__init_schema.sql`)

The migration is the canonical schema definition. The optional `src/main/resources/schema.sql` fallback must have equivalent tables, constraints, indexes, and triggers.

```mermaid
erDiagram
    rounds ||--o{ tickets : "contains"
    tickets ||--o| prize_reservations : "may reserve"
    rounds ||--o{ ledger_entries : "referenced by"
    ledger_transactions ||--o{ ledger_entries : "contains"
    ledger_transactions {
        VARCHAR transaction_id PK
        TIMESTAMPTZ created_at
    }
    ledger_entries {
        BIGINT sequence_no PK
        VARCHAR entry_id UK
        VARCHAR transaction_id FK
        BIGINT round_id
        VARCHAR account_id
        VARCHAR entry_type
        VARCHAR token_symbol
        NUMERIC amount
        TIMESTAMPTZ occurred_at
        TEXT payload
        CHAR payload_hash
        CHAR previous_hash
        CHAR entry_hash UK
    }
    rounds {
        BIGINT round_id PK
        VARCHAR state
        VARCHAR token_symbol
        NUMERIC(28,8) ticket_price
        NUMERIC(28,8) ticket_sales_total
        NUMERIC(28,8) rollover_balance_in
        NUMERIC(28,8) protocol_fee_amount
        NUMERIC(28,8) net_distributable_pool
        NUMERIC(28,8) prizes_reserved_total
        NUMERIC(28,8) payouts_claimed_total
        NUMERIC(28,8) rollover_balance_out
        TEXT vrf_request_commitment
        TEXT vrf_seed
        TEXT vrf_round_salt
        TEXT vrf_output_hex
        TEXT vrf_verification_hash
        TEXT winning_combination
        TIMESTAMPTZ opened_at
        TIMESTAMPTZ locked_at
        TIMESTAMPTZ drawn_at
        TIMESTAMPTZ settled_at
    }
    tickets {
        BIGINT ticket_id PK
        BIGINT round_id FK
        VARCHAR player_address
        TEXT combination
        NUMERIC(28,8) paid_amount
        INTEGER matched_count
        NUMERIC(28,8) payout_amount
        TIMESTAMPTZ registered_at
    }
    prize_reservations {
        VARCHAR reservation_id PK
        BIGINT ticket_id FK
        BIGINT round_id FK
        VARCHAR player_address
        VARCHAR token_symbol
        NUMERIC reserved_amount
        NUMERIC claimed_amount
        TIMESTAMPTZ created_at
    }
    idempotency_records {
        VARCHAR idempotency_key PK
        VARCHAR operation_name
        CHAR request_hash
        TEXT response_ref_id
        TIMESTAMPTZ created_at
    }
    token_vault_accounts {
        VARCHAR account_id PK
        VARCHAR token_symbol PK
        NUMERIC(28,8) balance
    }
```

```sql
-- ============================================================================
-- 1. DOUBLE-ENTRY AUDIT LEDGER (LedgerPort)
-- ============================================================================
CREATE TABLE ledger_transactions (
    transaction_id VARCHAR(128) PRIMARY KEY,
    created_at     TIMESTAMPTZ NOT NULL
);

CREATE TABLE ledger_entries (
    sequence_no      BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    entry_id         VARCHAR(128)  NOT NULL UNIQUE,
    transaction_id   VARCHAR(128) NOT NULL REFERENCES ledger_transactions(transaction_id),
    round_id         BIGINT        NOT NULL CHECK (round_id >= 0),
    account_id       VARCHAR(128)  NOT NULL,
    entry_type       VARCHAR(6)    NOT NULL CHECK (entry_type IN ('DEBIT', 'CREDIT')),
    token_symbol     VARCHAR(32)   NOT NULL,
    amount           NUMERIC(28,8) NOT NULL CHECK (amount > 0),
    occurred_at      TIMESTAMPTZ   NOT NULL,
    payload          TEXT          NOT NULL,
    payload_hash     CHAR(64)      NOT NULL,
    previous_hash    CHAR(64)      NOT NULL,
    entry_hash       CHAR(64)      NOT NULL UNIQUE
);

CREATE INDEX idx_ledger_transaction_id ON ledger_entries (transaction_id);
CREATE INDEX idx_ledger_round_id       ON ledger_entries (round_id);

-- Serialize appends, including the first append when the ledger has no entries.
CREATE TABLE ledger_chain_state (
    singleton_id SMALLINT PRIMARY KEY CHECK (singleton_id = 1),
    head_hash    CHAR(64) NOT NULL,
    head_sequence BIGINT NOT NULL CHECK (head_sequence >= 0)
);
INSERT INTO ledger_chain_state (singleton_id, head_hash, head_sequence)
VALUES (1, repeat('0', 64), 0);

CREATE OR REPLACE FUNCTION reject_ledger_mutation()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'LEDGER_IMMUTABLE: UPDATE and DELETE are not allowed';
END;
$$;

CREATE TRIGGER trg_ledger_prevent_update
BEFORE UPDATE ON ledger_entries
FOR EACH ROW EXECUTE FUNCTION reject_ledger_mutation();

CREATE TRIGGER trg_ledger_prevent_delete
BEFORE DELETE ON ledger_entries
FOR EACH ROW EXECUTE FUNCTION reject_ledger_mutation();

-- ============================================================================
-- 2. OPERATIONAL ROUND, TICKET, AND VAULT STATE
-- ============================================================================
CREATE TABLE rounds (
    round_id                BIGINT PRIMARY KEY CHECK (round_id > 0),
    state                   VARCHAR(7) NOT NULL CHECK (state IN ('OPEN', 'LOCKED', 'DRAWING', 'SETTLED')),
    token_symbol            VARCHAR(32) NOT NULL,
    ticket_price            NUMERIC(28,8) NOT NULL,
    ticket_sales_total      NUMERIC(28,8) NOT NULL,
    rollover_balance_in     NUMERIC(28,8) NOT NULL,
    protocol_fee_amount     NUMERIC(28,8) NOT NULL,
    net_distributable_pool  NUMERIC(28,8) NOT NULL,
    prizes_reserved_total   NUMERIC(28,8) NOT NULL DEFAULT 0,
    payouts_claimed_total   NUMERIC(28,8) NOT NULL DEFAULT 0,
    rollover_balance_out    NUMERIC(28,8) NOT NULL,
    vrf_request_commitment  TEXT,
    vrf_seed                TEXT,
    vrf_round_salt          TEXT,
    vrf_output_hex          TEXT,
    vrf_verification_hash   TEXT,
    winning_combination     TEXT,
    opened_at               TIMESTAMPTZ NOT NULL,
    locked_at               TIMESTAMPTZ,
    drawn_at                TIMESTAMPTZ,
    settled_at              TIMESTAMPTZ
);

CREATE TABLE tickets (
    ticket_id        BIGINT PRIMARY KEY CHECK (ticket_id > 0),
    round_id         BIGINT NOT NULL REFERENCES rounds(round_id),
    player_address   VARCHAR(128) NOT NULL,
    combination      TEXT NOT NULL,
    paid_amount      NUMERIC(28,8) NOT NULL,
    matched_count    INTEGER NOT NULL DEFAULT 0,
    payout_amount    NUMERIC(28,8) NOT NULL DEFAULT 0,
    registered_at    TIMESTAMPTZ NOT NULL
);

CREATE TABLE prize_reservations (
    reservation_id  VARCHAR(128) PRIMARY KEY,
    ticket_id       BIGINT NOT NULL UNIQUE REFERENCES tickets(ticket_id),
    round_id        BIGINT NOT NULL REFERENCES rounds(round_id),
    player_address  VARCHAR(128) NOT NULL,
    token_symbol    VARCHAR(32) NOT NULL,
    reserved_amount NUMERIC(28,8) NOT NULL CHECK (reserved_amount > 0),
    claimed_amount  NUMERIC(28,8) NOT NULL DEFAULT 0 CHECK (claimed_amount >= 0),
    created_at      TIMESTAMPTZ NOT NULL,
    CHECK (claimed_amount <= reserved_amount)
);

CREATE INDEX idx_tickets_round_id     ON tickets (round_id);
CREATE INDEX idx_tickets_round_player ON tickets (round_id, player_address);
CREATE INDEX idx_prize_reservations_player ON prize_reservations (player_address);

CREATE TABLE token_vault_accounts (
    account_id   VARCHAR(128)  NOT NULL,
    token_symbol VARCHAR(32)   NOT NULL,
    balance      NUMERIC(28,8) NOT NULL CHECK (balance >= 0),
    PRIMARY KEY (account_id, token_symbol)
);

-- ============================================================================
-- 3. COMMAND IDEMPOTENCY STORE (IdempotencyPort)
-- ============================================================================
CREATE TABLE idempotency_records (
    idempotency_key  VARCHAR(128) PRIMARY KEY,
    operation_name   VARCHAR(32) NOT NULL,
    request_hash     CHAR(64) NOT NULL,
    response_ref_id  TEXT NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL
);
```

`ledger_transactions.transaction_id` provides a database-enforced uniqueness boundary for ledger appends, while `idempotency_records.idempotency_key` prevents duplicate command processing. Vault balances are a transactional projection reconciled against the append-only ledger; synthetic initial funding must itself be recorded as a balanced ledger transaction.

---

## 4. Canonical Hash-Chain Specification (`HashChainService`)

To satisfy **Invariant 3** and **Invariant 4** (bit-for-bit deterministic replay across platforms and JVM versions), `HashChainService` enforces strict canonical serialization before computing SHA-256 digests.

### 4.1 Genesis Anchor

For the first entry $e_0$ (`sequence_no = 1`), `previousHash` MUST equal `"0".repeat(64)`:

```text
0000000000000000000000000000000000000000000000000000000000000000
```

### 4.2 Canonical Payload Format (`UTF-8`)

Every `LedgerEntry` serializes its immutable fields in a fixed pipe-delimited (`|`) order with zero whitespace padding, `BigDecimal.toPlainString()` scaled to `8`, and ISO-8601 UTC `Instant.toString()`:

```text
LEDGER_V1|{entryId}|{transactionId}|{roundId}|{accountId}|{entryType}|{tokenSymbol}|{amountPlain8}|{occurredAtIsoUtc}
```

> **Delimiter Injection Guard:** `entryId`, `transactionId`, `accountId`, and `tokenSymbol` MUST NOT contain `|` (and VRF identifiers MUST NOT contain `:`). Validation rejects illegal delimiter characters before hashing.

**Example Canonical Payload:**

```text
LEDGER_V1|ENT-00000001|TX-BET-00000001|1|0xSIM_PLAYER_001|DEBIT|SIM-USDC|10.00000000|2026-12-21T14:00:00Z
```

### 4.3 Digest Formulas

1. **Payload Hash:**

$$
\text{payloadHash} = \text{hex}_{\text{lower}}\big(\text{SHA-256}(\text{UTF-8}(\text{payload}))\big)
$$

2. **Chained Entry Hash:**

$$
\text{entryHash} = \text{hex}_{\text{lower}}\big(\text{SHA-256}(\text{UTF-8}(\text{previousHash} \parallel \text{payload}))\big)
$$

### 4.4 Batch Append Validation (`LedgerPort.appendTransaction`)

When `appendTransaction(transactionId, balancedEntries)` is invoked inside the application's PostgreSQL transaction:

1. **Non-Empty & Transaction Match:** Verify `balancedEntries` is non-empty and every entry has `entry.transactionId().equals(transactionId)`.
2. **Duplicate Transaction Guard:** Insert the transaction into `ledger_transactions`; a duplicate primary key raises an idempotency conflict (matching retries are handled earlier at the `IdempotencyPort` layer).
3. **Per-Currency Zero-Sum Check (Invariant 2):** Group entries by `tokenSymbol`. For each symbol:
   - Assert every `amount.value().compareTo(BigDecimal.ZERO) > 0`.
   - Assert $\sum \text{DEBIT} - \sum \text{CREDIT} = 0.00000000$. Otherwise throw `LedgerIntegrityException`.
4. **Sequential Hash-Chain Continuity (Invariant 3):**
   - Lock the singleton `ledger_chain_state` row using `SELECT ... FOR UPDATE`, then compare its `head_hash` with the first entry's `previousHash`.
   - Iterate through `balancedEntries` in list order:
     - Assert `entry.previousHash().equals(expectedPreviousHash)`.
     - Recompute `payloadHash` and `entryHash` via `HashChainService` and assert exact equality with `entry.payloadHash()` and `entry.entryHash()`.
     - Advance `expectedPreviousHash = entry.entryHash()`.
5. **Atomic Insert:** Insert all legs and update `ledger_chain_state` within the same database transaction. Any failure rolls back the transaction header, legs, head, vault projection, and operational changes.

---

## 5. Cross-Boundary Atomicity (PostgreSQL Vault ↔ Ledger)

`PostgresTokenVaultAdapter`, `LedgerPort`, and operational JPA repositories use the same PostgreSQL `DataSource` and transaction manager. Application use cases run within one `@Transactional` boundary; no production balance mutation is held only in JVM memory.

```text
@Transactional
executeUseCase() {
    lockAccountsInSortedOrder(accountIds)              // SELECT account rows FOR UPDATE by accountId, then tokenSymbol
    tokenVaultPort.transfer(...)                       // Updates PostgreSQL balance projection
    ledgerPort.appendTransaction(...)                  // Locks chain head, validates and appends entries
    operationalRepositories.save(...)                 // Round / Ticket / Idempotency
}                                                      // Commit or rollback together
```

**Lock order is part of the adapter contract:** lock all affected `(accountId, tokenSymbol)` rows in ascending `(accountId, tokenSymbol)` order, then lock `ledger_chain_state`, then write operational state. Every balance-changing path follows this order to avoid cycles between concurrent transfers. The database's unique constraints provide the final arbitration for duplicate transaction and idempotency keys.

The in-memory vault remains for unit tests and fault injection only. PostgreSQL integration tests exercise transaction rollback and concurrent transfers against a real database. On startup or after a simulated failure, a reconciliation check compares stored account projections with balances derived from the ledger and reports mismatches explicitly; it must not silently overwrite either source.

---

## 6. Automated Audit Verification (`AuditUseCase` Query Flow)

When `AuditUseCase.verifyProtocolInvariants(fromRound, toRound)` executes over settled rounds $[r_{\text{start}}, r_{\text{end}}]$:

1. **Full Chain Scan (Invariant 3):** Streams `ledger_entries` ordered by `sequence_no ASC` from genesis (`sequence_no = 1`) through the latest entry, verifying `previous_hash` linkage and recomputing every `payload_hash` and `entry_hash`. Sets `hashChainValid` and captures `ledgerHeadHash`.
2. **Per-Transaction & Global Double-Entry Zero-Sum Check (Invariant 2):**
   - Groups entries by `(transaction_id, token_symbol)` to ensure no two opposing errors mask each other across transactions.
   - Aggregates total `DEBIT - CREDIT` per `token_symbol` into `doubleEntryDeltas` (`Map<String, TokenAmount>`).
3. **Fund Conservation Check (Invariant 1):** Queries settled rounds in $[r_{\text{start}}, r_{\text{end}}]$, reconciles ticket allocations with `prize_reservations`, and includes the opening and closing outstanding prize reserves:

$$
\text{conservationDelta} = \left(R_{r_{\text{start}}-1} + \text{OutstandingPrizeReserve}_{r_{\text{start}}-1} + \sum_{r=r_{\text{start}}}^{r_{\text{end}}} B_r\right) - \left(\sum_{r=r_{\text{start}}}^{r_{\text{end}}} \text{PrizesClaimed}_r + \text{OutstandingPrizeReserve}_{r_{\text{end}}} + \sum_{r=r_{\text{start}}}^{r_{\text{end}}} F_r + R_{r_{\text{end}}}\right) = 0.00000000
$$

4. **Receipt Issuance:** Returns an immutable `AuditReceipt` containing `checkedAt` (from injected `Clock`), `roundRange`, `ledgerHeadHash`, `conservationDelta`, `doubleEntryDeltas`, `hashChainValid`, and:

$$
\text{passed} = \text{hashChainValid} \land (\forall s,\ \text{doubleEntryDeltas}[s] = 0) \land (\text{conservationDelta} = 0)
$$

---

## 7. Verification Matrix (Persistence & Ledger Test Coverage)

All integration tests reside under `src/test/java/systems/arthais/lottery/` following Maven Failsafe (`*IT`) conventions:

| Test Class | Target Components | Verified Guarantees |
| :--- | :--- | :--- |
| `integration/persistence/PostgresLedgerAdapterIT` | `PostgresLedgerAdapter`, `HashChainService`, PostgreSQL triggers | Genesis anchor `"0".repeat(64)`, canonical `LEDGER_V1` payload hashing, delimiter rejection, per-currency zero-sum enforcement, broken `previousHash` rejection, and trigger rejection of `UPDATE`/`DELETE`. |
| `integration/persistence/LedgerIntegrityIT` | `AuditUseCase`, PostgreSQL | Verify that invalid persisted chain data is detected by the audit flow and cannot produce a passing receipt. |
| `integration/persistence/PostgresAtomicityIT` | Application services, `PostgresTokenVaultAdapter`, JPA repositories | An injected failure rolls back vault balances, ledger rows, idempotency, and operational state together; concurrent transfer and lock-order tests run against PostgreSQL. |
| `integration/persistence/IdempotencyStoreIT` | `BettingUseCase`, `IdempotencyPort` | Duplicate `placeBet` with identical payload returns the original `Ticket` without duplicate ledger legs; duplicate key with altered combination throws `IdempotencyConflictException`. |
