# 01 - Architecture Overview

## 1. Purpose and Scope

> **Status — target architecture (planned):** This document describes the intended system, not the current implementation in full. The runnable CLI demonstrator is a narrower one-round subset using in-memory adapters. The 11-session core plan adds a Java file-backed ledger; PostgreSQL and web/API adapters are scheduled for extension sessions 12–19. See the [demonstrator scope](./07-mvp-requirements-and-decisions.md#13-initial-runnable-demonstrator).

The DeFi Lottery Protocol Simulator is a deterministic local financial simulation engine built with **Java 21**. It models a synthetic lottery protocol with deterministic round state transitions, simulated VRF verification, and an immutable double-entry accounting ledger. The planned durable ledger is a Java file-backed adapter; Spring Boot remains an outer application framework rather than the source of ledger correctness.

To keep runs deterministic and independent of external networks, randomness and price feeds are abstracted behind domain interfaces (**Ports**) and fulfilled by controllable local simulations (**Mocks**). The current demonstrator uses in-memory adapters. The planned file store implements the ledger port without requiring a database, network, or container.

> **Disclaimer:** This software is an architectural reference and simulation engine. It operates exclusively with synthetic data and simulated token balances, with no connection to live blockchain networks or real financial assets.

## 2. Architectural Style: Hexagonal (Ports & Adapters)

The system enforces a strict **Hexagonal Architecture** to isolate core protocol invariants from infrastructure, persistence, and simulated external providers.

![Hexagonal Architecture Diagram](./hexagonal-architecture.svg)

[Open SVG in full size](./hexagonal-architecture.svg)

### Layer Responsibilities

1. **Domain Core (`systems.arthais.lottery.domain`)**
   - Pure Java with zero framework annotations or external I/O dependencies.
   - Enforces exact decimal arithmetic (`BigDecimal` with fixed scale and `RoundingMode.HALF_EVEN`) to eliminate floating-point drift.
   - Manages the strict lifecycle of a lottery round via an explicit finite state machine.
   - Subpackages:
     - `model`: entities and aggregates (`Round`, `Ticket`, `PrizeTier`, `LedgerEntry`, `AuditReceipt`).
     - `vo`: immutable value objects (`TokenAmount`, `TicketCombination`, `VrfProof`, `RoundId`).
     - `statemachine`: lifecycle states, transition rules, and domain state exception (`RoundState`, `RoundStateTransitionValidator`, `DomainStateException`).
     - `service`: pure domain services (`PayoutCalculator`, `RolloverPolicy`, `HashChainService`).
2. **Ports (`systems.arthais.lottery.ports`)**
   - **Inbound (`ports.in`)**: driving use-case contracts (`RoundManagementUseCase`, `BettingUseCase`, `AuditUseCase`).
   - **Outbound (`ports.out`)**: core protocol contracts (`RandomnessPort`, `TokenVaultPort`, `PriceOraclePort`, `LedgerPort`) plus operational state/idempotency contracts (`RoundRepositoryPort`, `TicketRepositoryPort`, `IdempotencyPort`). Note: `LedgerPort` is strictly the append-only audit ledger.
   - See [03 - Ports & Deterministic Mocks](./03-ports-and-mocks.md) for full method signatures, fault-injection hooks, account mapping, and canonical VRF/ledger rules.
3. **Application Layer (`systems.arthais.lottery.application.service`)**
   - Orchestrates workflows using an injected `java.time.Clock` and coordinates domain aggregates with outbound ports. The planned file-backed ledger will provide atomic ledger transaction frames; it is not implemented in the current demonstrator.
   - Maps inbound use cases to aggregate transitions (e.g., `executeDraw` → `Round.applyVrfResult(VrfProof)`, `settleRound` → `Round.settlePayouts(...)`).
   - Guarantees strict idempotency for ticket purchases and vault/ledger transfers.
4. **Inbound & Outbound Adapters (`systems.arthais.lottery.adapters`)**
   - **Simulated Mocks (`adapters.out.mock`)**: deterministic implementations (`DeterministicVrfMock`, `InMemoryTokenVaultMock`, `StaticPriceOracleMock`) enabling repeatable stress tests, edge-case injection (e.g., oracle delays, zero-winner rollovers), and instant settlement.
   - **Persistence (`adapters.out.persistence.file`)**: planned Java NIO append-only ledger store with canonical records, checksums, hash-chain verification, and deterministic recovery. The in-memory ledger remains the current demonstrator adapter. See [04 - File-Backed Persistence & Double-Entry Ledger](./04-persistence-and-ledger.md).
   - **Extension UI (`adapters.in.web`)**: a local dashboard and REST API are planned for extension sessions 14–16; neither is required for the 11-session core.

## 3. Core Subsystems & Data Flow

### 3.1 Round Lifecycle State Machine

Every lottery round progresses strictly through four immutable states (`OPEN -> LOCKED -> DRAWING -> SETTLED`):

- **`OPEN`**: Accepts ticket purchases via `registerTicket(...)`; validates canonical ticket numbers and locks simulated bets in `TokenVaultPort`.
- **`LOCKED`**: Entered via `closeBetting()` at round cutoff; freezes bets, records `vrfRequestCommitment`, and requests verifiable entropy from `RandomnessPort`.
- **`DRAWING`**: Entered via `applyVrfResult(VrfProof)` once a matching proof arrives; freezes `vrfProof` and derives the immutable `winningCombination`.
- **`SETTLED`**: Entered via `settlePayouts(...)`; computes tier allocations, protocol fee, prize reserves, and rollover, appends balanced double-entry records via `LedgerPort`, and stamps `settledAt` from an injected `Clock`. Later claims move a player's reserved prize into their balance; unclaimed prizes do not roll over.

See [02 - Domain Model & Protocol Invariants](./02-domain-and-invariants.md) for the complete state-transition table, mathematical formulas, and automated invariants.

### 3.2 Double-Entry Audit Ledger

Every movement of simulated funds (ticket purchase, protocol fee allocation, prize reservation, prize claim, and jackpot rollover) generates balanced debit and credit entries linked by a SHA-256 hash chain. At any point, the system can run an invariant check verifying:

$$
R_0 + \sum_{r=1}^{N} B_r = \sum_{r=1}^{N} \text{PrizesClaimed}_r + \text{OutstandingPrizeReserve}_N + \sum_{r=1}^{N} F_r + R_N
$$

## 3.3 Identity and Access Perspectives

The system exposes two separate identity perspectives:

- **Player perspective:** a mock-wallet account selector for local simulation, with access limited to round information, ticket purchase, owned tickets, prize claims, and public audit views.
- **Operator perspective:** email/password and MFA-based staff authentication, with role-based access to administration, round operations, vault reconciliation, fault injection, and audit reports.

A mock-wallet session selects a seeded synthetic player identity; it does not prove control of an external address. It grants no staff capabilities, and an administrator session grants no player betting capability unless a separate player identity is explicitly selected and authorized.

The access model uses server-side sessions, capability-based authorization, and CSRF protection. Mock-wallet selection identifies a seeded synthetic player account; it does not prove control of an external wallet and does not use a signature or nonce challenge. Staff authentication uses password hashing, with MFA required for privileged operations in production deployments. Authentication events are kept outside the immutable protocol ledger and recorded in separate operational audit logs.

See [06 - Authentication and Authorization](./06-authentication-and-authorization.md) for the complete principal, role, session, endpoint, and security model.

## 4. Package Structure (`src/main/java`)

The repository follows the standard **Maven** layout for Java 21 / Spring Boot (`src/main/java`, `src/main/resources`, and `src/test/java`):

![Package Structure Diagram](./package-structure.svg)

[Open SVG in full size](./package-structure.svg)

### Test Layout (`src/test/java/systems/arthais/lottery`)

- `unit`: domain rules, value objects, and state-machine transition tests.
- `invariants`: accounting consistency checks ($R_0 + \sum B_r = \sum \text{payouts} + \sum \text{fees} + R_N$).
- `integration`: end-to-end flows using deterministic mocks and, when implemented, the file-backed ledger.

## 5. Runtime Constraints & Design Decisions

- **Local Infrastructure**: The core requires only Java 21, Maven, and a writable local filesystem. It must run without PostgreSQL, Docker, or external network access; Maven dependencies must be available in the local cache for offline builds.
- **Deterministic Replayability**: Because `DeterministicVrfMock` accepts configurable seeds, any multi-round simulation can be replayed bit-for-bit to verify payout distribution and rollover behavior.
- **Extensible Milestone Design**: The file store and application remain behind ports, allowing database and UI adapters in the extension phase without moving accounting correctness out of the Java core. See [05 - Milestones Roadmap](./05-milestones-roadmap.md) for the 19-session implementation plan.
