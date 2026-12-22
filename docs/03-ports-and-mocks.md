# 03 - Ports & Deterministic Mocks

## 1. Purpose and Hexagonal Boundary Rules

To maintain 100% deterministic offline execution and prevent infrastructure leakage into the domain core (`systems.arthais.lottery.domain`), all external capabilities and user-facing entry points are defined as pure Java interfaces under `systems.arthais.lottery.ports`.

### Architectural Boundary Constraints

1. **Zero Framework Leakage in Ports:** Interfaces in `ports.in` and `ports.out` MUST NOT import Spring annotations (`@Service`, `@Repository`, `@Transactional`, `@Profile`), persistence entities, or HTTP/JSON DTOs. Spring stereotypes belong exclusively in `application.service` and `adapters.*`.
2. **Domain Types Only:** Port method signatures MUST exclusively accept and return domain aggregates, value objects (`RoundId`, `TokenAmount`, `TicketCombination`, `VrfProof`, `AuditReceipt`, `LedgerEntry`, `Round`, `Ticket`), pure Java exceptions, or standard JDK types (`Instant`, `List`, `Optional`, `String`).
3. **Deterministic Failure Injection:** All outbound mocks (`systems.arthais.lottery.adapters.out.mock`) expose programmatic fault-injection hooks (e.g., commitment mismatch, insufficient balance, stale oracle price) to verify edge cases and invariants without network flakiness. One-shot failure hooks use `AtomicBoolean` and reset automatically after firing unless documented as sticky.
4. **Exception Ownership (Pure Java):**
   - Domain state/validation errors (e.g., `DomainStateException`, currency mismatch, canonical combination bounds) live in `domain`.
   - Port/adapter contract errors (`InvalidVrfProofException`, `InsufficientVaultBalanceException`, `OracleUnavailableException`, `IdempotencyConflictException`, `LedgerIntegrityException`) are pure unchecked exceptions with zero framework dependencies, thrown at the boundary where the violation occurs.

> **Note on Operational Persistence:** `LedgerPort` is strictly the append-only accounting ledger (`LedgerEntry`). Operational state for `Round`, `Ticket`, and persisted `idempotencyKey` records is isolated behind `RoundRepositoryPort`, `TicketRepositoryPort`, and `IdempotencyPort`, implemented with PostgreSQL and Spring Data JPA. The ledger, vault balance projection, and operational changes participate in the same database transaction. See [04 - Persistence & Double-Entry Audit Ledger](./04-persistence-and-ledger.md).

The initial runnable demonstrator implements only a one-round subset of these target contracts with in-memory adapters. The broader multi-round persistence, idempotency, and production-facing contracts described below remain planned work.

The method signatures and adapter guarantees in this document define the target contracts; they are not a declaration that all of those interfaces or adapters already exist in the demonstrator.

## 2. Inbound Ports (`systems.arthais.lottery.ports.in`)

Inbound ports define the primary driving use cases orchestrated by the Application Layer (`systems.arthais.lottery.application.service`) and invoked by the local Web UI/REST controller (`adapters.in.web`) or automated simulation runners.

### 2.1 `RoundManagementUseCase`

Controls the lifecycle progression of a lottery round (`OPEN -> LOCKED -> DRAWING -> SETTLED`).

| Method Signature | Preconditions, Domain Mapping & Behavior |
| :--- | :--- |
| `Round openRound(RoundId roundId, TokenAmount ticketPrice, TokenAmount rolloverIn)` | Initializes a new `Round` in `OPEN` state. If `rolloverIn > 0`: for genesis (`r = 1`, $R_0 > 0$), transfers `VAULT_GENESIS -> VAULT_ROUND_POOL:{roundId}` and appends a balanced ledger transaction; for subsequent rounds (`r > 1`), verifies `rolloverIn == previousRound.rolloverBalanceOut` ($R_{r-1}$) and transfers `VAULT_ROLLOVER_RESERVE -> VAULT_ROUND_POOL:{roundId}`. |
| `Round closeBetting(RoundId roundId)` | Calls `round.closeBetting()` (`OPEN -> LOCKED`). Freezes ticket registrations, generates deterministic `vrfRequestCommitment`, and dispatches `RandomnessPort.requestRandomness(roundId, requestCommitment)`. |
| `Round executeDraw(RoundId roundId)` | Calls `RandomnessPort.fulfillRandomness(roundId, requestCommitment)`, verifies `RandomnessPort.verifyProof(proof)` and commitment match, then invokes `round.applyVrfResult(proof)` (`LOCKED -> DRAWING`) to freeze `vrfProof` and derive immutable `winningCombination`. |
| `Round settleRound(RoundId roundId)` | Evaluates winning tickets, computes $F_r$, $P_{\text{net}}$, tier shares, per-ticket payouts, `dust`, `splitDust`, and $R_r$ via `PayoutCalculator` and `RolloverPolicy`. Executes vault transfers before appending balanced double-entry records to `LedgerPort`, stamps `settledAt` via injected `Clock`, and invokes `round.settlePayouts(...)` (`DRAWING -> SETTLED`). |
| `Optional<Round> findRound(RoundId roundId)` | Read-only lookup of a round's current state and financial totals. |

### 2.2 `BettingUseCase`

Handles player ticket purchases and payout queries.

| Method Signature | Preconditions & Behavior |
| :--- | :--- |
| `Ticket placeBet(String idempotencyKey, RoundId roundId, String playerAddress, TicketCombination combination)` | Validates `round.state == OPEN` and canonical combination bounds. Transfers `ticketPrice` from `playerAddress` to `VAULT_ROUND_POOL:{roundId}` via `TokenVaultPort`, appends balanced `DEBIT`/`CREDIT` entries in `LedgerPort`, and registers the `Ticket` with a deterministic monotonic `ticketId`. Replaying the **same** `idempotencyKey` with the **same** command payload returns the previously issued `Ticket` without double-charging; reusing `idempotencyKey` with a **different** payload throws `IdempotencyConflictException`. |
| `List<Ticket> listTicketsByRound(RoundId roundId)` | Returns all registered tickets for a round ordered deterministically by monotonic `ticketId`. |
| `List<Ticket> listTicketsByPlayer(RoundId roundId, String playerAddress)` | Returns all tickets owned by a synthetic player address within a round, ordered by monotonic `ticketId`. |

### 2.3 `AuditUseCase`

Provides accounting and ledger-integrity verification over the ledger and round history.

| Method Signature | Preconditions & Behavior |
| :--- | :--- |
| `AuditReceipt verifyProtocolInvariants(RoundId fromRound, RoundId toRound)` | Executes automated verification across rounds $[r_{\text{start}}, r_{\text{end}}]$ checking **Invariant 1** (Conservation of Funds, including $R_0$), **Invariant 2** (Double-Entry Zero-Sum per `transactionId` and globally per token symbol), and **Invariant 3** (SHA-256 Hash-Chain Integrity). Returns a verifiable `AuditReceipt` anchored by `ledgerHeadHash` (note: **Invariants 4 & 5** are verified by the automated test suite). |
| `List<LedgerEntry> getLedgerEntries(RoundId roundId)` | Retrieves the ordered double-entry records associated with a specific round. |

## 3. Outbound Ports (`systems.arthais.lottery.ports.out`)

Outbound ports abstract external blockchain oracles, custodial/escrow vaults, price feeds, and immutable append-only audit persistence.

### 3.1 `RandomnessPort`

Abstracts Verifiable Random Function (VRF) entropy generation and proof verification.

```java
public interface RandomnessPort {
    String requestRandomness(RoundId roundId, String requestCommitment);
    VrfProof fulfillRandomness(RoundId roundId, String requestCommitment);
    boolean verifyProof(VrfProof proof);
}
```

#### Canonical VRF Proof Specification

To keep `02-domain-and-invariants.md` and `RandomnessPort` implementations strictly consistent, all UTF-8 string concatenations use `:` as the delimiter (field values MUST NOT contain `:`) and lowercase hexadecimal encoding:

- `requestCommitment = SHA-256(roundId + ":" + roundSalt)`
- `outputBytes = SHA-256(seed + ":" + roundSalt + ":" + requestCommitment)` (32 bytes)
- `verificationHash = SHA-256("VRF_PROOF_V1:" + seed + ":" + roundSalt + ":" + requestCommitment + ":" + hex(outputBytes))`

#### Contract Guarantees

- `requestRandomness` binds a unique `requestCommitment` to a pending VRF request and returns a deterministic request correlation ID.
- `fulfillRandomness` produces a `VrfProof` whose `requestCommitment` MUST match the commitment recorded on the `Round` when entering `LOCKED`.
- `verifyProof` deterministically recomputes `outputBytes` and `verificationHash` from `(seed, roundSalt, requestCommitment)` and validates exact equality—returning `false` when proof fields do not match.

### 3.2 `TokenVaultPort`

Abstracts synthetic token balances, player accounts, protocol fee treasury, and per-round escrow pools. The target runtime will use a PostgreSQL-backed adapter; the in-memory implementation currently powers the CLI demonstrator and is also suitable for unit tests and fault-injection scenarios.

```java
public interface TokenVaultPort {
    void createAccount(String accountId, TokenAmount initialBalance);
    TokenAmount getBalance(String accountId, String tokenSymbol);
    void transfer(String transactionId, String fromAccount, String toAccount, TokenAmount amount);
}
```

#### Standard System Accounts

- `VAULT_GENESIS`: Source of initial simulator reserve $R_0$ and synthetic player funding.
- `VAULT_ROUND_POOL:{roundId}`: Per-round escrow holding active ticket sales $B_r$ and carried-in rollover $R_{r-1}$ prior to settlement (isolates concurrent rounds if ever enabled).
- `VAULT_PROTOCOL_TREASURY`: Accumulates protocol fees $F_r$.
- `VAULT_ROLLOVER_RESERVE`: Holds $R_r$ between settlement of round $r$ and opening of round $r+1$.
- `VAULT_PLAYER_PRIZES:{playerAddress}`: Holds winner allocations until the player claims them; these amounts never expire or roll over.
- `0xSIM_PLAYER_*`: Synthetic player wallet accounts.

#### Double-Entry Flow Mapping (Vault ↔ Ledger)

Every `TokenVaultPort.transfer` corresponds to a balanced `LedgerPort.appendTransaction` with the exact same `transactionId` and token symbol:

| Protocol Event | `DEBIT` Account | `CREDIT` Account | Amount |
| :--- | :--- | :--- | :--- |
| Genesis seed ($R_0 > 0$) | `VAULT_GENESIS` | `VAULT_ROUND_POOL:{r}` | $R_0$ |
| Rollover carry-in ($r > 1$) | `VAULT_ROLLOVER_RESERVE` | `VAULT_ROUND_POOL:{r}` | $R_{r-1}$ |
| Ticket purchase (`placeBet`) | `0xSIM_PLAYER_*` | `VAULT_ROUND_POOL:{r}` | `ticketPrice` |
| Protocol fee allocation | `VAULT_ROUND_POOL:{r}` | `VAULT_PROTOCOL_TREASURY` | $F_r$ |
| Prize reservation (per winning ticket) | `VAULT_ROUND_POOL:{r}` | `VAULT_PLAYER_PRIZES:{playerAddress}` | `payoutPerTicket_i` |
| Prize claim | `VAULT_PLAYER_PRIZES:{playerAddress}` | `0xSIM_PLAYER_*` | Claimed amount |
| Rollover carry-out (no-winner allocations + dust) | `VAULT_ROUND_POOL:{r}` | `VAULT_ROLLOVER_RESERVE` | $R_r$ |

#### Contract Guarantees

- Balances are keyed by `(accountId, tokenSymbol)` so one account can safely hold multiple synthetic tokens without cross-currency collisions.
- `createAccount` rejects duplicate `(accountId, tokenSymbol)` keys and negative initial balances.
- `transfer` rejects mismatched token symbols, self-transfers (optional guard), and zero/negative amounts.
- `transfer` rejects amounts exceeding `fromAccount` balance (strict non-negative balance invariant).
- `transfer` enforces **strict idempotency** per `transactionId`: identical `(fromAccount, toAccount, amount)` retries are no-ops; reusing `transactionId` with different parameters throws `IdempotencyConflictException`.

### 3.3 `PriceOraclePort`

Provides deterministic synthetic token valuation (e.g., `SIM-USDC` to `USD` reference rate) for UI reporting and optional threshold displays. **Oracle rates never alter core settlement math in the round's native token.**

```java
public interface PriceOraclePort {
    TokenAmount getReferencePrice(String baseSymbol, String quoteSymbol, Instant asOf);
}
```

#### Contract Guarantees

- Purely parameterized by `asOf` (sourced from the injected `Clock`), ensuring historical replays evaluate identical reference prices.

### 3.4 `LedgerPort`

Defines append-only storage and retrieval for immutable double-entry accounting records (`LedgerEntry`); its PostgreSQL adapter is planned.

```java
public interface LedgerPort {
    void appendTransaction(String transactionId, List<LedgerEntry> balancedEntries);
    Optional<LedgerEntry> findLatestEntry();
    List<LedgerEntry> findAllOrdered();
    List<LedgerEntry> findByRoundId(RoundId roundId);
}
```

#### Contract Guarantees

- `appendTransaction` atomically validates **all** of the following before persisting:
  1. `balancedEntries` is non-empty and every entry's `transactionId` matches the argument.
  2. `transactionId` has not already been appended (idempotency and transaction consistency).
  3. **Per token symbol**, $\sum \text{DEBIT} - \sum \text{CREDIT} = 0.00000000$ (no cross-currency cancellation) and every leg amount is strictly positive (`> 0`).
  4. **Full sequential chain check:**
     - `balancedEntries.getFirst().previousHash()` equals `findLatestEntry().map(LedgerEntry::entryHash).orElse("0".repeat(64))`.
     - For every subsequent entry $j \ge 1$ in the batch, `balancedEntries.get(j).previousHash()` equals `balancedEntries.get(j - 1).entryHash()`.
     - For every entry $e$ in the batch, `HashChainService` recomputation matches `e.entryHash()`.
- Exposes **no** update or delete methods (append-only immutability).

### 3.5 Atomicity Between `TokenVaultPort` and `LedgerPort`

In the planned PostgreSQL runtime, the vault balance projection, ledger append, idempotency record, and operational state changes use the same transaction manager and database transaction. A failure rolls back all database changes together. `InMemoryTokenVaultMock` is used by the current CLI demonstrator and isolated unit tests; its behavior is not the planned production atomicity mechanism.

The PostgreSQL adapter locks affected account rows in ascending `(accountId, tokenSymbol)` order before applying transfers, then serializes ledger-head updates using the persisted chain-state row. Every code path follows this lock order to reduce deadlock risk. Database-level uniqueness constraints remain the final guard against duplicate idempotency keys and transaction IDs.

## 4. Deterministic Outbound Mocks (`systems.arthais.lottery.adapters.out.mock`)

The target design's mocks are stateful in-memory adapters configurable via constructors/test builders. The current CLI runtime selects in-memory mocks; the planned persistent application runtime will select PostgreSQL adapters.

### 4.1 `DeterministicVrfMock` (implements `RandomnessPort`)

Simulates an on-chain VRF coordinator (e.g., Chainlink VRF) using deterministic SHA-256 hashing rather than non-deterministic PRNGs.

#### Entropy & Combination Derivation Algorithm

1. Configured with an explicit `masterSeed` (`String` or `byte[]`) at initialization.
2. Given `roundId` and `requestCommitment` (bound to `roundSalt`):
   - Computes `outputBytes = SHA-256(masterSeed + ":" + roundSalt + ":" + requestCommitment)`.
   - Computes `verificationHash = SHA-256("VRF_PROOF_V1:" + masterSeed + ":" + roundSalt + ":" + requestCommitment + ":" + hex(outputBytes))`.
3. Maps `outputBytes` to `k` distinct integers in $[1, N]$ using **counter-extended rejection sampling** (eliminating modulo bias and preventing byte exhaustion):
   - For counter `c = 0, 1, 2, ...`, compute `stream_c = SHA-256(outputBytes || uint32be(c))` and consume unsigned bytes/words rejecting values above the largest multiple of `N`.
   - Stop when `k` distinct integers are collected, then sort ascending into `TicketCombination`.

#### Supported Test & Fault-Injection Hooks

- `withMasterSeed(String seed)`: Guarantees identical multi-round sequences across runs (Invariant 4).
- `withForcedWinningCombination(RoundId roundId, TicketCombination forced)`: Test-only helper that deterministically searches a synthetic `roundSalt` (or round-scoped override `seed`) whose SHA-256 stream yields `forced` via the exact same rejection-sampling algorithm—so `verifyProof` still passes honestly without bypassing cryptography.
- `simulateCorruptedProofNextCall()`: **One-shot** hook (`AtomicBoolean`) returning a `VrfProof` with an altered `verificationHash` or mismatched `requestCommitment` to verify that `executeDraw` / `Round.applyVrfResult(...)` rejects invalid proofs and leaves the `Round` in `LOCKED`.

### 4.2 `InMemoryTokenVaultMock` (implements `TokenVaultPort`)

Simulates deterministic ERC-20 token custody and atomic escrow transfers with `BigDecimal` (`SCALE = 8`) precision.

#### Behavior

- Stores balances in `ConcurrentHashMap<AccountCurrencyKey, TokenAmount>`, where `AccountCurrencyKey` is a Java record `(String accountId, String tokenSymbol)`.
- Tracks processed transfers in `ConcurrentHashMap<String, TransferRecord>` (mapping `transactionId` to `(fromAccount, toAccount, amount)`) to guarantee strict idempotency and detect conflicting replays (`IdempotencyConflictException`).
- Throws `InsufficientVaultBalanceException` if `fromAccount` lacks sufficient funds.
- Provides `takeSnapshot()` / `restoreSnapshot(VaultSnapshot)` so the Application Layer can roll back multi-transfer settlements atomically on failure.

#### Supported Test & Fault-Injection Hooks

- `seedPlayerBalance(String playerAddress, TokenAmount amount)`: Initializes synthetic player funds from `VAULT_GENESIS` before simulation runs.
- `snapshotBalances()`: Exports an immutable map of all `(accountId, tokenSymbol)` balances for reconciliation against `LedgerPort`.
- `simulateTransferFailureNextCall()`: **One-shot** hook (`AtomicBoolean`) throwing a simulated vault lock/revert exception to verify rollback consistency between `TokenVaultPort` and `LedgerPort`.

### 4.3 `StaticPriceOracleMock` (implements `PriceOraclePort`)

Provides deterministic exchange rates without external HTTP calls.

#### Behavior

- Defaults to a fixed `1.00000000` parity rate for `SIM-USDC/USD`.
- Supports step schedules keyed by `(baseSymbol, quoteSymbol)` and sorted `Instant` effective-from thresholds (`NavigableMap<Instant, TokenAmount>`), returning `floorEntry(asOf)`.

#### Supported Test & Fault-Injection Hooks

- `setPrice(String baseSymbol, String quoteSymbol, TokenAmount price)`: Sets a constant override rate for deterministic valuation scenarios.
- `setPriceAt(String baseSymbol, String quoteSymbol, Instant effectiveFrom, TokenAmount price)`: Adds a time-stepped rate entry evaluated against `asOf`.
- `simulateStaleOracle()` / `clearFaults()`: **Sticky** flag throwing `OracleUnavailableException` until `clearFaults()` is called, verifying graceful degradation in reporting endpoints without halting core settlement invariants.

## 5. End-to-End Interaction Flow (Ports & Mocks)

### 5.1 Call-Tree Summary (Core Round Operations)

![Ports & Mocks Interaction Flow Diagram](./ports-interaction-flow.svg)

[Open SVG in full size](./ports-interaction-flow.svg)

### 5.2 Complete Sequence Diagram (Including `openRound` & `AuditUseCase`)

```mermaid
sequenceDiagram
    autonumber
    actor Caller as Web UI / Sim Runner
    participant App as Application Service
    participant Domain as Round / Services
    participant VRF as RandomnessPort (Mock)
    participant Vault as TokenVaultPort (Mock)
    participant Ledger as LedgerPort (PostgreSQL adapter, planned)

    Caller->>App: openRound(roundId, ticketPrice, rolloverIn)
    App->>Domain: new Round(OPEN)
    opt rolloverIn > 0
        App->>Vault: transfer(txId, GENESIS or ROLLOVER_RESERVE, ROUND_POOL, rolloverIn)
        App->>Ledger: appendTransaction(txId, balancedEntries)
    end

    Caller->>App: placeBet(idempotencyKey, roundId, player, combination)
    App->>Vault: transfer(txId, player, ROUND_POOL, ticketPrice)
    App->>Ledger: appendTransaction(txId, balancedEntries)
    App->>Domain: round.registerTicket(...)

    Caller->>App: closeBetting(roundId)
    App->>Domain: round.closeBetting() [OPEN -> LOCKED]
    App->>VRF: requestRandomness(roundId, requestCommitment)

    Caller->>App: executeDraw(roundId)
    App->>VRF: fulfillRandomness(roundId, requestCommitment)
    VRF-->>App: VrfProof
    App->>VRF: verifyProof(proof)
    App->>Domain: round.applyVrfResult(proof) [LOCKED -> DRAWING]

    Caller->>App: settleRound(roundId)
    App->>Domain: PayoutCalculator + RolloverPolicy
    App->>Vault: transfer payouts, fee, and rolloverOut (snapshot-guarded)
    App->>Ledger: appendTransaction(txId, balancedEntries)
    App->>Domain: round.settlePayouts(...) [DRAWING -> SETTLED]

    Caller->>App: verifyProtocolInvariants(from, to)
    App->>Ledger: findAllOrdered()
    App-->>Caller: AuditReceipt (ledgerHeadHash, passed)
```

## 6. Verification Matrix (Ports & Mocks Test Coverage)

All test classes reside under `src/test/java/systems/arthais/lottery/` following Maven Surefire (`*Test`) and Failsafe (`*IT`) conventions:

| Test Class | Target Components | Verified Guarantees |
| :--- | :--- | :--- |
| `unit/adapters/DeterministicVrfMockTest` | `DeterministicVrfMock`, `VrfProof` | Same seed/salt/commitment yields identical `TicketCombination`; counter-extended rejection sampling avoids modulo bias and byte exhaustion; invalid proof fields fail `verifyProof`; `withForcedWinningCombination` still passes `verifyProof`. |
| `unit/adapters/InMemoryTokenVaultMockTest` | `InMemoryTokenVaultMock` | Rejects negative balances, duplicate account creation, and symbol mismatches; enforces strict `transactionId` idempotency and throws `IdempotencyConflictException` on mismatched replay; snapshot rollback restores prior balances. |
| `unit/adapters/StaticPriceOracleMockTest` | `StaticPriceOracleMock` | Constant parity default, `asOf` step schedule determinism (`floorEntry`), sticky `OracleUnavailableException` and `clearFaults()` recovery. |
| `invariants/ProtocolInvariantsTest` | `PayoutCalculator`, `RolloverPolicy`, `HashChainService`, `LedgerPort` | Verifies Invariants 1–5 across multi-round simulations including `R_0 > 0`, split dust, per-ticket floor dust, zero-winner rollovers, canonical payload replay, and state immutability. |
| `integration/FullRoundSettlementIT` | All Inbound/Outbound Ports + PostgreSQL adapters | End-to-end `OPEN -> LOCKED -> DRAWING -> SETTLED` execution with transaction rollback, zero-winner rollover, multi-winner dust split, and final `AuditUseCase.verifyProtocolInvariants(...)` receipt. |
