# DeFi Lottery Protocol Simulator

A local, deterministic financial simulation of a decentralized lottery protocol. The current command-line demonstrator exercises a small, runnable subset of the planned MVP: hexagonal boundaries, exact monetary arithmetic, a single lottery-round lifecycle, and double-entry accounting auditability.

The project uses synthetic data and mock balances. It does not connect to public blockchain networks, custody real assets, accept real payments, or use real wallet keys.

> Copyright and use permissions for project-authored material are described in [LICENSE](LICENSE). Third-party dependencies remain subject to their own license terms.
>
> **Project stage:** The documents describe the intended MVP and its TO BE architecture. They are not a claim that every documented feature is already implemented. The current demonstrator's exact scope is listed in [07 - MVP Requirements and Decisions](docs/07-mvp-requirements-and-decisions.md#13-initial-runnable-demonstrator).

## Target MVP scope (planned)

The planned MVP covers the complete lifecycle of a lottery round:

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

## Target architecture

The target system follows a hexagonal architecture (ports and adapters). The demonstrator applies these boundaries to its in-memory CLI flow; web and PostgreSQL adapters remain planned:

- **Domain:** Pure domain model, state machine, payout calculations, and accounting rules.
- **Ports:** Inbound use-case contracts and outbound persistence, vault, oracle, and randomness contracts.
- **Application:** Use-case orchestration and transactional boundaries.
- **Adapters:** Deterministic mocks, PostgreSQL/JPA persistence, and a local web interface.

![Hexagonal Architecture](docs/hexagonal-architecture.svg)

## Target identity and access (planned)

The planned application separates player identities from internal staff identities:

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
        in/cli/
        out/
          mock/
      application/service/
      domain/model/
      domain/service/
      domain/vo/
      ports/
        in/
        out/
  test/
    java/systems/arthais/lottery/
      adapters/
      application/
      domain/service/
      domain/vo/
docs/
```

This is the current implemented structure. PostgreSQL migrations/adapters, the HTTP API, browser dashboards, and the broader test layers remain planned work in the milestone roadmap.

## Target domain and protocol design

These sections describe the intended domain contract. The current demonstrator runs one round with a single six-match prize tier; it does not yet implement the full target MVP.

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
- Permanent reservation of unclaimed winner prizes.
- Rollover of no-winner allocations and rounding dust.

Fund conservation requires:

```text
R0 + sum(B_r) = sum(claims) + outstanding prize reserves + sum(fees) + R_N
```

### Accounting Ledger

Fund movements are represented by `DEBIT` and `CREDIT` records grouped by a shared `transactionId`. Each transaction must sum to zero per token symbol.

The ledger uses a SHA-256 hash chain with canonical payload serialization, a fixed genesis anchor, and sequential verification. Historical modifications or deletions invalidate the chain.

## Perspectives

### Player perspective (planned UI)

Players use the public or customer-facing dashboard to:

- Select a mock wallet account.
- View open rounds and prize tiers.
- Purchase synthetic tickets.
- Review their tickets and payouts.
- Claim eligible prizes without an expiration deadline.
- Verify audit and round results.

Betting requests require the selected mock account to match the player address and to have sufficient synthetic balance.

### Operator perspective (planned UI)

Authenticated operators use an administration area with no direct access to the public betting interface unless explicitly assigned a player role. Operators can:

- Open and close rounds.
- Trigger draws and settlements.
- Manually open the next round after settlement.
- Monitor vault balances and transaction status.
- Activate controlled fault-injection scenarios.
- Review audit reports.

Sensitive operations require appropriate roles and, for production deployments, re-authentication and MFA.

### Auditor perspective (planned UI)

Auditors have read-only access to:

- Round history.
- Ticket records.
- Ledger entries and chain verification.
- Protocol invariant reports.
- Replay and deterministic seed information.

## Target authentication and authorization (planned)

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

## Runtime requirements and planned infrastructure

- Java 21
- Maven
- Local PostgreSQL for the planned persistent application
- A browser for the planned dashboard
- Chrome for optional future Playwright end-to-end tests

The demonstrator runs without PostgreSQL or a browser. The target system is intended to run without Docker and without external CDN or runtime network dependencies.

## Run and verify the demonstrator

The project requires Java 21 and Maven. From the repository root, run the automated tests:

```shell
mvn -o test
```

Expected result: `BUILD SUCCESS` and 10 tests passing. The `-o` option tells Maven to work offline; required Maven artifacts must already be in the local cache.

Then run the one-round, in-memory demonstration:

```shell
mvn -o spring-boot:run "-Dspring-boot.run.arguments=--lottery.demo.enabled=true"
```

The report should include values like these (Spring Boot startup messages may appear before it):

```text
Round state: SETTLED
Winning numbers: 04,20,23,46,49,55
Tickets: 2 | winners: 1
Ticket sales: 20.00000000 SIM-USDC
Demo protocol fee (10%): 2.00000000 SIM-USDC
Reserved prizes: 18.00000000 SIM-USDC
Rollover: 0.00000000 SIM-USDC
Audit: PASS
  Hash chain: PASS
  Double-entry: PASS
  Vault reconciliation: PASS
  Round conservation: PASS
```

The balances should show `990 SIM-USDC` for player 1, `490 SIM-USDC` for player 2, `18 SIM-USDC` reserved for player 1, `2 SIM-USDC` in the protocol treasury, and zero rollover. The seed, round identifier, clock, and sample tickets are fixed, so the output is reproducible. The first sample ticket intentionally matches the generated numbers to exercise a winning settlement.

The 10% fee and single six-match prize tier are demonstration fixtures, not final product decisions. The so-called VRF is a deterministic mock, not production-grade randomness or a real verifiable random function. This run uses synthetic in-memory accounts and does not require PostgreSQL, a browser, a wallet, network access, or real funds.

Tests are organized under:

```text
src/test/java/systems/arthais/lottery/adapters/
src/test/java/systems/arthais/lottery/application/
src/test/java/systems/arthais/lottery/domain/
```

## PostgreSQL (planned; not in the demonstrator)

The current `pom.xml` does not include PostgreSQL/JPA dependencies, and the repository does not yet contain a PostgreSQL adapter or migration. The following configuration describes the planned runtime only:

Runtime database configuration should be supplied through environment variables:

```properties
LOTTERY_DATABASE_URL=jdbc:postgresql://localhost:5432/lottery_sim
LOTTERY_DATABASE_USERNAME=<username>
LOTTERY_DATABASE_PASSWORD=<password>
```

Never commit real credentials. Use environment variables or local files excluded by Git.

The persistence specification, planned SQL schema, hash-chain rules, and transaction boundaries are documented in [04 - Persistence and Double-Entry Audit Ledger](docs/04-persistence-and-ledger.md).

## Project Status

The repository includes a runnable one-round demonstration and focused tests. PostgreSQL, the REST API, staff authentication, and browser UI remain planned work. The demonstration overlaps parts of milestones M1-M3, but does not by itself mean those milestones or their full acceptance criteria are complete. Milestones M1-M9 cover:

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

## License (MIT)

Project-authored material is licensed under the MIT License in [LICENSE](LICENSE). Third-party dependencies remain subject to their respective license terms.
