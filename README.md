# DeFi Lottery Protocol Simulator

A local, deterministic financial simulation of a decentralized lottery protocol. The MVP demonstrates hexagonal architecture, exact monetary arithmetic, lottery round state transitions, and double-entry accounting auditability.

The project uses synthetic data and mock balances. It does not connect to public blockchain networks, custody real assets, accept real payments, or use real wallet keys.

> The repository is proprietary. See [LICENSE](LICENSE).

## MVP scope

The MVP covers the complete lifecycle of a lottery round:

1. Open a round and accept ticket purchases.
2. Close betting.
3. Generate and verify a deterministic simulated VRF proof.
4. Calculate tier prizes and payout allocations.
5. Settle the round and update accounting records.
6. Allow eligible players to claim reserved prizes.
7. Let the operator manually open the next round.
8. Audit protocol invariants, balances, and the ledger hash chain.

The domain uses fixed-scale `BigDecimal` values with eight decimal places. It does not call system randomness, `Instant.now()`, or `UUID.randomUUID()`. IDs, seeds, and timestamps are supplied through injected application components or a `Clock`, enabling deterministic replay.

The default ticket model is **6 distinct numbers selected from 1 through 60**. This is a product decision documented in [07 - MVP Requirements and Decisions](docs/07-mvp-requirements-and-decisions.md).

## Architecture

The project follows a hexagonal architecture (ports and adapters):

- **Domain:** Pure domain model, state machine, payout calculations, and accounting rules.
- **Ports:** Inbound use-case contracts and outbound persistence, vault, oracle, and randomness contracts.
- **Application:** Use-case orchestration and transactional boundaries.
- **Adapters:** Deterministic mocks, PostgreSQL/JPA persistence, and a local web interface.

![Hexagonal Architecture](docs/hexagonal-architecture.svg)

## Identity and access

The application separates player identities from internal staff identities:

- **Player:** uses the mock wallet selector and performs ticket purchases and prize claims.
- **Operator:** closes betting, executes draws, settles rounds, and manually opens the next round.
- **Administrator:** manages internal users and role assignments.
- **Auditor:** read-only audit access is an optional later MVP extension.

The mock wallet selector is not real wallet authentication. It switches among seed accounts with synthetic balances and does not use private keys, signatures, MetaMask, Phantom, or public blockchain nodes.

Administrators authenticate locally. The first administrator is created by a protected first-start bootstrap using configuration supplied by the local environment; there is no default password. The last super-administrator cannot be removed or disabled.

For the full identity model, see [06 - Authentication and Authorization](docs/06-authentication-and-authorization.md).

## Project Structure

```text
src/
  main/
    java/systems/arthais/lottery/
      adapters/
        in/web/
        out/
          mock/
          persistence/
      application/service/
      domain/
        model/
        service/
        statemachine/
        vo/
      ports/
        in/
        out/
    resources/
      db/migration/
  test/
    java/systems/arthais/lottery/
      integration/
      invariants/
      unit/
docs/
scripts/
```

The repository currently contains the project structure, port contracts, and initial simulated adapters. Maven configuration and the remaining domain, application, persistence, and web implementations are developed incrementally according to the milestone plan.

## Core Components

### Domain and State Machine

A round follows only these states:

```text
OPEN -> LOCKED -> DRAWING -> SETTLED
```

- `OPEN`: Accepts tickets.
- `LOCKED`: Freezes betting and records the VRF request commitment.
- `DRAWING`: Receives a valid proof and freezes the winning combination.
- `SETTLED`: Calculates payouts, protocol fees, rollover, and accounting entries.

Backward, repeated, or skipped transitions are rejected by the domain.

### Prize and Rollover Mathematics

Prize calculation considers:

- Round sales `B_r`.
- Rollover carried from the previous round `R_(r-1)`.
- Protocol fee charged only on new ticket sales.
- Prize tier weights.
- Floor division for per-ticket payouts.
- Rollover of unclaimed allocations and rounding dust.

Fund conservation requires:

```text
R0 + sum(B_r) = sum(payouts) + sum(fees) + R_N
```

### Accounting Ledger

Fund movements are represented by `DEBIT` and `CREDIT` records grouped by a shared `transactionId`. Each transaction must sum to zero per token symbol.

The ledger uses a SHA-256 hash chain with canonical payload serialization, a fixed genesis anchor, and sequential verification. Historical modifications or deletions invalidate the chain.

## Perspectives

### Player perspective

Players use the public or customer-facing dashboard to:

- Select a mock wallet account.
- View open rounds and prize tiers.
- Purchase synthetic tickets.
- Review their tickets and payouts.
- Claim eligible prizes without an expiration deadline.
- Verify audit and round results.

Betting requests require the selected mock account to match the player address and to have sufficient synthetic balance.

### Operator perspective

Authenticated operators use an administration area with no direct access to the public betting interface unless explicitly assigned a player role. Operators can:

- Open and close rounds.
- Trigger draws and settlements.
- Manually open the next round after settlement.
- Monitor vault balances and transaction status.
- Activate controlled fault-injection scenarios.
- Review audit reports.

Sensitive operations require appropriate roles and, for production deployments, re-authentication and MFA.

### Auditor perspective

Auditors have read-only access to:

- Round history.
- Ticket records.
- Ledger entries and chain verification.
- Protocol invariant reports.
- Replay and deterministic seed information.

## Authentication and Authorization

The system uses two authentication flows:

| Principal | Authentication | Session | Authorizes |
|---|---|---|---|
| Player / mock wallet | Local account selector | Browser selection plus optional application session | Buying tickets and viewing wallet-owned records |
| Administrator or operator | Username and password | Server-side HTTP session | Staff operations according to assigned capabilities |
| Auditor | Username and password, if enabled | Server-side HTTP session | Read-only reporting |

Authorization is role and capability based. Examples include `PLAYER`, `ROUND_OPERATOR`, `USER_ADMIN`, `AUDITOR`, and `SUPER_ADMIN`. Mock wallet selection is a player identity and does not confer staff capabilities.

See [06 - Authentication and Authorization](docs/06-authentication-and-authorization.md) for threat boundaries, failure cases, and implementation decisions.

## Documentation

- [01 - Architecture Overview](docs/01-architecture-overview.md)
- [02 - Domain Model and Protocol Invariants](docs/02-domain-and-invariants.md)
- [03 - Ports and Deterministic Mocks](docs/03-ports-and-mocks.md)
- [04 - Persistence and Double-Entry Audit Ledger](docs/04-persistence-and-ledger.md)
- [05 - Milestones Roadmap](docs/05-milestones-roadmap.md)
- [06 - Authentication and Authorization](docs/06-authentication-and-authorization.md)
- [07 - MVP Requirements and Decisions](docs/07-mvp-requirements-and-decisions.md)

## Planned Requirements

- Java 21
- Maven
- Local PostgreSQL
- A browser for the local dashboard
- Chrome for optional Playwright end-to-end tests

The system is intended to run without Docker and without external CDN or network dependencies.

## Build and Tests

The repository must include a Maven `pom.xml` before Maven commands can be used. Once the M1 milestone is complete:

```powershell
mvn test
mvn verify
```

Tests are organized under:

```text
src/test/java/.../unit/
src/test/java/.../invariants/
src/test/java/.../integration/
```

## PostgreSQL

Runtime database configuration should be supplied through environment variables:

```properties
LOTTERY_DATABASE_URL=jdbc:postgresql://localhost:5432/lottery_sim
LOTTERY_DATABASE_USERNAME=<username>
LOTTERY_DATABASE_PASSWORD=<password>
```

Never commit real credentials. Use environment variables or local files excluded by Git.

The persistence specification, SQL migration, hash-chain rules, and transaction boundaries are documented in [04 - Persistence and Double-Entry Audit Ledger](docs/04-persistence-and-ledger.md).

## Project Status

The repository is developed incrementally. Milestones M1-M9 cover:

| Milestone | Scope |
|---|---|
| M1 | Maven bootstrap and value objects |
| M2 | Aggregate, state machine, and pure domain rules |
| M3 | Ports and deterministic mocks |
| M4 | PostgreSQL, JPA, migrations, and ledger |
| M5 | Application services and atomicity |
| M6 | Invariant fuzzing and replay |
| M7 | REST API and RFC 7807 errors |
| M8 | Local dashboard and end-to-end tests |
| M9 | Optional extensions |

See the [complete roadmap](docs/05-milestones-roadmap.md) for objectives, deliverables, and acceptance gates.

## Diagrams

- [Hexagonal architecture](docs/hexagonal-architecture.svg)
- [Package structure](docs/package-structure.svg)
- [Ports interaction flow](docs/ports-interaction-flow.svg)
- [Round state machine](docs/round-state-machine.svg)

## License

This project is proprietary software. Review [LICENSE](LICENSE) before using, copying, modifying, or distributing the source code.
