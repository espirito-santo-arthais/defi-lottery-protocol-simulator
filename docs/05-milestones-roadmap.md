# 05 - Milestones Roadmap

## 1. Delivery Strategy & Working Principles

> **Status:** This is the planned roadmap, not a report of completed milestones. The current runnable demonstrator overlaps a subset of M1-M3, but milestone completion requires meeting each milestone's full deliverables and acceptance gate.

This roadmap decomposes the **DeFi Lottery Protocol Simulator** into self-contained, test-verified engineering milestones sized for focused **3–4 hour implementation sessions**. Every milestone leaves the repository compiling cleanly, passes its verification gate offline via Maven, and builds strictly outward following the Hexagonal Architecture defined in [01 - Architecture Overview](./01-architecture-overview.md).

### Milestone Definition of Done (Applies to Every Milestone)

- Zero new network dependencies required to compile or run tests offline (`mvn test` / `mvn verify`).
- Architectural boundaries respected: zero Spring/persistence/HTTP imports inside `systems.arthais.lottery.domain` or `systems.arthais.lottery.ports`.
- All new and previously passing unit, invariant, and integration tests pass.
- Documentation (`docs/01`–`07`) updated if any contract, schema column, or architectural decision evolves.
- Clean Git commit/tag marking the milestone boundary (e.g., `m1-domain-vo`, `m2-domain-core`, ...).

### Milestone Overview

```mermaid
flowchart LR
    M1["M1: Bootstrap & VOs (3h)"] --> M2["M2: Aggregate, FSM & Services (3.5h)"]
    M2 --> M3["M3: Ports & Mocks (3.5h)"]
    M3 --> M4["M4: PostgreSQL JPA & Ledger (4h)"]
    M4 --> M5["M5: App Services & Atomicity (4h)"]
    M5 --> M6["M6: Stress & Invariant Fuzzing (3h)"]
    M5 --> M7["M7: REST API & ProblemDetail (3.5h)"]
    M7 --> M8["M8: Dashboard, Playwright E2E & Seed (4h)"]
    M6 --> M9["M9: Stretch Extensions (3-4h each)"]
    M8 --> M9
```

| Milestone | Scope | Est. Effort | Primary Layer(s) |
| :--- | :--- | :---: | :--- |
| **M1** | Project Bootstrap, Maven Tooling & Domain Value Objects | ~3.0 h | Build, `domain.vo` |
| **M2** | Round Aggregate, State Machine & Pure Domain Services | ~3.5 h | `domain.model`, `domain.statemachine`, `domain.service` |
| **M3** | Inbound/Outbound Port Contracts & Deterministic Mocks | ~3.5 h | `ports.in`, `ports.out`, `adapters.out.mock` |
| **M4** | PostgreSQL Persistence, JPA, Migrations & Ledger | ~4.0 h | `adapters.out.persistence`, `db/migration` |
| **M5** | Application Services, Transactional Atomicity & Audit | ~4.0 h | `application.service`, Integration Tests |
| **M6** | Multi-Round Invariant Fuzzing & Replay Profiling | ~3.0 h | `src/test/.../invariants` |
| **M7** | Local REST API, DTO Mapping & RFC 7807 Error Handling | ~3.5 h | `adapters.in.web` |
| **M8** | Local Web Dashboard, Playwright E2E & Demo/Seed Runner | ~4.0 h | `adapters.in.web`, `resources`, `scripts`, E2E tests |
| **M9** | Stretch Extensions (Multi-Token, Merkle Proofs, Chaos Suite) | ~3–4 h each | Cross-layer |

*(Core scope M1–M8: ~28.5 hours across 8 sessions. With M9 stretch milestones: ~37.5–40.5 hours.)*

---

## 2. Core Milestones (M1 – M8)

### M1 — Project Bootstrap, Maven Tooling & Domain Value Objects (~3.0 h)

**Objective:** Establish a reproducible offline Java 21 / Spring Boot Maven build and implement immutable, precision-safe domain value objects with zero framework dependencies.

**Deliverables:**
- `pom.xml` configured for Java 21, Spring Boot, JUnit 5, AssertJ, Maven Surefire (`*Test`), and Maven Failsafe (`*IT`).
- Value objects under `systems.arthais.lottery.domain.vo`:
  - `RoundId` (positive monotonic `long` starting at `1`).
  - `TokenAmount` (`BigDecimal`, `SCALE = 8`, `HALF_EVEN` percentage scaling, `FLOOR` division, currency-mismatch guard, non-negative invariant).
  - `TicketCombination` (canonical ascending sorted distinct integers in $[1, N]$, zero-padded CSV formatting).
  - `VrfProof` (canonical fields and validation matching [03 - Ports & Deterministic Mocks](./03-ports-and-mocks.md#31-randomnessport)).
- Spring Boot entry point kept minimal (`LotterySimulatorApplication`) and architecture boundary check (e.g., ArchUnit or lightweight import test) ensuring `domain` stays framework-free.
- Initial `.gitignore`, proprietary `LICENSE`, and baseline `README.md`.

**Key Engineering Discussions / Trade-offs:**
- Java `record` compactness vs explicit defensive copying (`List.copyOf` in `TicketCombination`).
- Rejecting `BigDecimal` inputs with excess precision (`RoundingMode.UNNECESSARY`) vs explicit rounding methods on `TokenAmount`.

**Acceptance Gate (`mvn test`):**
- `TokenAmountTest`: addition/subtraction, currency mismatch rejection, underflow rejection, `HALF_EVEN` vs `FLOOR` rounding edge cases (`0.00000001`, `0.00000003`, `0.00000005`).
- `TicketCombinationTest`: duplicate rejection, out-of-range rejection, order-independent equality (`[6,5,4,3,2,1]` == `[1,2,3,4,5,6]`), CSV formatting.
- `RoundIdTest`: non-positive rejection and equality/ordering.

---

### M2 — Round Aggregate, State Machine & Pure Domain Services (~3.5 h)

**Objective:** Implement the complete pure-Java domain model, strict forward-only state machine, prize/rollover math, and canonical SHA-256 hash-chain service per [02 - Domain Model & Protocol Invariants](./02-domain-and-invariants.md).

**Deliverables:**
- `domain.statemachine`: `RoundState`, `RoundStateTransitionValidator`, `DomainStateException`.
- `domain.model`: `Round`, `Ticket`, `PrizeTier`, `LedgerEntry` (`DEBIT`/`CREDIT` legs), `AuditReceipt` (`doubleEntryDeltas` map).
- `domain.service`:
  - `PayoutCalculator` (strict fee on $B_r$ only, `FLOOR` tier shares, exact `splitDust`, per-ticket floor division).
  - `RolloverPolicy` ($R_r$ = no-winner shares + per-ticket dust + `splitDust`; unclaimed winner awards remain reserved).
  - `HashChainService` (`LEDGER_V1|...` canonical UTF-8 payload, delimiter injection guard for `|` and `:`, `"0".repeat(64)` genesis anchor, lowercase hex SHA-256).

**Key Engineering Discussions / Trade-offs:**
- Assigning `splitDust` to rollover reserve $R_r$ vs adding residual directly into the Jackpot tier share.
- Enforcing `Round` immutability after `SETTLED` and `winningCombination` immutability immediately upon entering `DRAWING`.

**Acceptance Gate (`mvn test`):**
- Exhaustive state-transition matrix tests (all valid transitions + every invalid backward/skip/duplicate transition throws `DomainStateException`).
- `PayoutCalculatorTest` covering exact division, repeating fractions (`1/3`, `1/7`), zero-winner rounds, partial-tier winners, and `R_0 > 0` (asserting no double taxation on prior rollover).
- `HashChainServiceTest` asserting canonical serialization, delimiter rejection, and detection of ledger-integrity mismatches.

---

### M3 — Inbound/Outbound Port Contracts & Deterministic Mocks (~3.5 h)

**Objective:** Finalize all Java interfaces in `ports.in` and `ports.out` and implement all stateful deterministic mocks with fault-injection hooks per [03 - Ports & Deterministic Mocks](./03-ports-and-mocks.md).

**Deliverables:**
- Inbound interfaces (`ports.in`): `RoundManagementUseCase`, `BettingUseCase`, `AuditUseCase`.
- Outbound interfaces (`ports.out`): `RandomnessPort`, `TokenVaultPort`, `PriceOraclePort`, `LedgerPort`, `RoundRepositoryPort`, `TicketRepositoryPort`, `IdempotencyPort`.
- Pure Java boundary exceptions (`InvalidVrfProofException`, `InsufficientVaultBalanceException`, `OracleUnavailableException`, `IdempotencyConflictException`, `LedgerIntegrityException`).
- Outbound mocks (`adapters.out.mock`, annotated `@Profile("mock")`):
  - `DeterministicVrfMock` (counter-extended rejection sampling, honest `withForcedWinningCombination`, one-shot `simulateCorruptedProofNextCall`).
  - `InMemoryTokenVaultMock` (`AccountCurrencyKey`, strict `TransferRecord` idempotency conflict check, `takeSnapshot`/`restoreSnapshot`, one-shot `simulateTransferFailureNextCall`).
  - `StaticPriceOracleMock` (`NavigableMap<Instant, TokenAmount>` step schedules, `setPrice`, `setPriceAt`, sticky `simulateStaleOracle`/`clearFaults`).

**Key Engineering Discussions / Trade-offs:**
- Counter-extended rejection sampling vs naive `% N` (eliminating modulo bias & byte exhaustion).
- Honest `roundSalt`/seed override search for forced winning combinations vs bypassing `verifyProof`.
- Detecting idempotency key reuse with altered payloads.

**Acceptance Gate (`mvn test`):**
- `DeterministicVrfMockTest`, `InMemoryTokenVaultMockTest`, and `StaticPriceOracleMockTest` passing with statistical uniformity sanity check on rejection sampling and verification of every fault-injection hook (one-shot reset vs sticky clear).

---

### M4 — PostgreSQL Persistence, Migrations & Immutable Hash-Chain Ledger (~4.0 h)

**Objective:** Implement the PostgreSQL schema, immutability triggers, `LedgerPort`, and operational JPA persistence adapters per [04 - Persistence & Double-Entry Audit Ledger](./04-persistence-and-ledger.md).

**Deliverables:**
- `src/main/resources/db/migration/V1__init_schema.sql` with `NUMERIC(28, 8)` amounts, ledger records, unique transaction registry, chain-head state, immutability triggers, rounds, tickets, vault accounts, and idempotency records.
- Spring Data JPA entities and repositories mapped to the versioned PostgreSQL schema; `spring.jpa.hibernate.ddl-auto=validate`.
- `PostgresLedgerAdapter` implementing `LedgerPort` with batch validation (non-empty, unique `transactionId`, per-symbol zero-sum, and full hash-chain continuity).
- `PostgresTokenVaultAdapter` implementing `TokenVaultPort` against the same database and transaction manager as ledger and operational repositories.
- Primary Flyway migrations plus an equivalent `schema.sql` Spring SQL initialization fallback for environments where Flyway is unavailable; enable one schema initialization path at a time.

**Key Engineering Discussions / Trade-offs:**
- Keep database rows as persistence models and map them to framework-free domain objects at the adapter boundary.
- Choose transaction and lock boundaries so concurrent operations lock account rows by ascending `accountId`, then the ledger-head row.

**Acceptance Gate (`mvn verify`):**
- PostgreSQL integration tests: genesis anchor, multi-leg chain continuity, cross-currency imbalance rejection, broken mid-batch `previousHash` rejection, and trigger rejection of `UPDATE`/`DELETE`.
- Verify Hibernate schema validation against the migration-created PostgreSQL schema.
- `IdempotencyStoreIT`: duplicate matching command returns original reference; mismatched payload throws `IdempotencyConflictException`.

---

### M5 — Application Services, Cross-Boundary Atomicity & Audit (~4.0 h)

**Objective:** Wire domain core, ports, PostgreSQL adapters, and test mocks in `application.service` with injected `java.time.Clock`, deterministic ID generators, shared database transactions, and runtime invariant auditing.

**Deliverables:**
- `RoundManagementService`, `BettingService`, `AuditService` implementing `ports.in`.
- Deterministic monotonic sequence providers for `RoundId`, `TicketId`, and `entryId`.
- `@Transactional` use cases that atomically update PostgreSQL vault balances, append ledger records, and save operational state.
- Deterministic account-row lock ordering (`accountId` ascending) before locking the ledger head, with concurrency tests and explicit reconciliation of vault balance projections against ledger totals.
- Complete double-entry flow covering `Genesis Seed`, `Rollover Carry-In`, `Ticket Purchase`, `Protocol Fee`, `Prize Reservation`, `Prize Claim`, and `Rollover Carry-Out`.
- `AuditUseCase.verifyProtocolInvariants(fromRound, toRound)` checking Invariants 1–3, including outstanding prize reserves, claimed prizes, and per-transaction + global `doubleEntryDeltas`.

**Key Engineering Discussions / Trade-offs:**
- Ordering `TokenVaultPort` transfers inside `settleRound` (single batch snapshot vs per-winner idempotent legs).
- Reconstructing and reconciling PostgreSQL vault balance projections from ledger entries after a restart or injected failure.

**Acceptance Gate (`mvn verify`):**
- `FullRoundSettlementIT`: complete multi-round scenario (Round 1 genesis $R_0 > 0$ + zero-winner rollover → Round 2 multi-winner tie split with `dust` + `splitDust` → `AuditReceipt.passed() == true`).
- `PostgresAtomicityIT`: injected database failure rolls back vault, ledger, and operational changes; concurrent PostgreSQL transfers verify lock ordering, idempotency, and no lost balance updates.

---

### M6 — Multi-Round Invariant Fuzzing & Replay Profiling (~3.0 h)

**Objective:** Stress-test protocol correctness across hundreds or thousands of deterministically seeded rounds to uncover subtle rounding, rollover, replay, or performance regressions.

**Deliverables:**
- `ProtocolInvariantsTest` under `src/test/java/systems/arthais/lottery/invariants/` running:
  - 500–1,000+ seeded rounds with varied ticket prices (including `0.00000001` micro-bets), fee rates (`0%`, `2.5%`, `12.3456%`), and player counts.
  - Zero-winner streaks testing large rollover accumulation without double-taxing prior rollovers.
  - Multi-winner tie collisions triggering heavy per-ticket floor `dust` and `splitDust`.
  - **Bit-for-bit replay test (Invariant 4):** two independent fresh PostgreSQL databases fed identical seed/clock/commands produce identical final `ledgerHeadHash` and identical `AuditReceipt`.
  - Basic benchmark logging average settlement time and full hash-chain scan duration at 10k+ ledger entries.

**Key Engineering Discussions / Trade-offs:**
- Property-based testing (manual seeded generator vs jqwik) while keeping offline dependencies lean.
- Periodic audit checkpointing once `ledger_entries` grows large.

**Acceptance Gate (`mvn test` / `mvn verify`):**
- All 5 system invariants pass on every fuzzed run with zero delta (`0.00000000`) and identical replay hashes across runs.

---

### M7 — Local REST API, DTO Mapping & RFC 7807 Error Handling (~3.5 h)

**Objective:** Expose `ports.in` use cases through clean Spring Web MVC controllers under `adapters.in.web` with explicit DTOs, input validation, and structured error responses.

**Deliverables:**
- REST endpoints (e.g., `/api/v1/rounds`, `/api/v1/rounds/{id}/bets`, `/api/v1/rounds/{id}/close`, `/api/v1/rounds/{id}/draw`, `/api/v1/rounds/{id}/settle`, `/api/v1/audit/verify`, `/api/v1/audit/ledger/{roundId}`, `/api/v1/vault/balances`).
- Request/response Java `record` DTOs strictly decoupled from domain models and JPA entities.
- `@RestControllerAdvice` mapping exceptions (`DomainStateException`, `IdempotencyConflictException`, `InsufficientVaultBalanceException`, `InvalidVrfProofException`, `OracleUnavailableException`, `LedgerIntegrityException`) to RFC 7807 `ProblemDetail` responses (`400`/`404`/`409`/`422`/`503`).
- `Idempotency-Key` HTTP header support on `POST /bets`.
- Oracle degradation handling on valuation endpoints (core settlement unaffected when `StaticPriceOracleMock.simulateStaleOracle()` is active).
- Wallet challenge/verification endpoints and staff login endpoints following [06 - Authentication and Authorization](./06-authentication-and-authorization.md).
- Server-side sessions and capability-based authorization for player, operator, and auditor endpoints.

**Key Engineering Discussions / Trade-offs:**
- Numeric formatting in JSON responses (serializing `TokenAmount` as exact decimal string `"1250.50000000"` rather than JSON float to avoid JavaScript precision loss!).
- Separating admin/simulation control endpoints (fault injection, seed) from protocol endpoints.

**Acceptance Gate (`mvn verify`):**
- `MockMvc` / `*IT` tests verifying HTTP status codes, `ProblemDetail` payloads, `Idempotency-Key` replay/conflict semantics, validation errors, and stale-oracle graceful degradation.

---

### M8 — Local Web Dashboard & Demo / Seed Runner (~4.0 h)

**Objective:** Provide a locally hosted browser dashboard and repeatable CLI seed/demo scripts so users can explore rounds, inspect VRF results, and review the accounting ledger.

**Deliverables:**
- Offline server-rendered dashboard (Thymeleaf or static HTML/CSS/vanilla JS served from `src/main/resources/` — **zero external CDN links**):
  - Overview of active/historical rounds, rollover growth, and treasury fees.
  - Interactive forms to open a round, place bets, close betting, execute draw, and settle payouts.
  - VRF Proof Inspector showing `seed`, `roundSalt`, `requestCommitment`, `outputBytes`, `verificationHash`, and winning numbers.
  - Live Audit Ledger Explorer displaying `DEBIT`/`CREDIT` legs, `previousHash → entryHash` linkage, and real-time `AuditReceipt` verification badge.
- Demo/seed runner (`scripts/` + Spring `@Profile("demo")` runner) populating synthetic players (`0xSIM_PLAYER_001..010`) and multiple pre-settled + one open round deterministically.
- Separate player and staff navigation, including mock-wallet selection, staff login, role-based menus, and local demo controls.
- Playwright E2E tests in Chrome against the running local dashboard, covering round display, ticket submission, settlement, and a passing audit receipt. Use the already provisioned browser/test runner in offline environments.
- Finalized `README.md` with quick-start commands, architecture summary, and troubleshooting notes.

**Key Engineering Discussions / Trade-offs:**
- Pure HTML/CSS + minimal vanilla JS vs HTMX/Thymeleaf for zero build-step frontend simplicity inside a Maven-only repo.
- Preserving `BigDecimal` string formatting in UI tables and formatting USD valuation safely when oracle is unavailable.

**Acceptance Gate (`mvn verify` + Playwright E2E):**
- Running the application against local PostgreSQL serves the dashboard on `localhost`; the seed script executes repeatably from a clean database; Chrome E2E flows complete and show `AuditReceipt.passed() == true`.

---

## 3. Stretch Milestones (M9 — Optional Deep-Dive Extensions)

Each stretch milestone is independent (~3–4 h each) and extends the protocol without breaking core domain invariants:

### M9a — Multi-Token Pools & Dynamic Fee Curves (~3.5 h)
- Support simultaneous pools denominated in distinct synthetic tokens (`SIM-USDC`, `SIM-ETH`) with isolated `VAULT_ROUND_POOL:{roundId}:{symbol}` escrow and independent `TokenAmount` validation.
- Introduce a pluggable `FeePolicy` strategy (flat fee vs volume-tiered fee curve) while preserving Invariants 1–5 per token symbol.

### M9b — Merkle-Tree Ticket Inclusion Proofs (~3.5 h)
- Build a deterministic SHA-256 Merkle tree over all canonically serialized tickets when transitioning `OPEN -> LOCKED`.
- Store `tickets_merkle_root` on `Round` and expose an endpoint/service generating and verifying inclusion proofs showing no ticket was added, altered, or dropped after cutoff.

### M9c — Chaos Fault-Injection Harness & Audit Bundle Export (~3.5 h)
- Add a deterministic scenario runner exercising oracle outages, corrupted VRF retries, insufficient-balance rejections, vault transfer reverts, PostgreSQL transaction failures, and ledger-integrity audit failures.
- Export a self-contained JSON/CSV audit bundle (rounds, tickets, ledger entries, VRF proofs, `AuditReceipt`) verifiable by a standalone offline verification script in `scripts/`.
