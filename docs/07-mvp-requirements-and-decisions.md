# 07 - MVP Requirements and Decisions

## 1. Purpose

This document records product and engineering decisions that are not optional implementation details. It complements the architecture and domain documents and takes precedence over conflicting examples that appear in older prompts or notes.

## 2. Scope

The MVP is a 100% local simulation with:

- Java 21 and Spring Boot;
- PostgreSQL local;
- a browser-based interface;
- synthetic USDC balances;
- deterministic domain behavior;
- simulated VRF/entropy;
- append-only double-entry accounting;
- offline assets and dependencies.

The application must not contact public blockchain networks or process real wallet keys or payments.

## 3. User Profiles

### Player

The player uses only mock player identities. A player can:

- select a seed wallet;
- disconnect or switch mock wallet;
- view the own balance;
- view the current open round;
- buy tickets;
- view owned and historical tickets;
- view owned prize allocations;
- claim an eligible prize.

Player capabilities are fixed. Administrators cannot assign or remove individual player capabilities.

### Operator

The operator runs the protocol. An operator can:

- close betting;
- execute a draw;
- settle a round;
- monitor protocol metrics;
- manually open the next round.

The operator cannot manage platform users.

### Administrator

The administrator manages internal identities and role assignments. An administrator can:

- create, change, or disable operators;
- create or change additional administrators;
- assign staff capabilities.

The administrator does not automatically receive operator or player capabilities. Those capabilities must be assigned separately.

The last active super-administrator cannot be removed or disabled.

No staff user may remove, disable, or change their own account status, role, or capabilities. A user may change their own password through an authenticated password-change flow. Administrators may manage other staff accounts, subject to the last-super-administrator safeguard.

## 4. Mock Wallet Selector

The MVP provides a frontend selector only for seed player wallets:

| Address | Label | Role | Initial mock balance |
|---|---|---|---|
| `0x71C089A1` | Player 1 | PLAYER | `1000.00000000 USDC` |
| `0x3A9B12F4` | Player 2 | PLAYER | `500.00000000 USDC` |
| `0x9F2E44B0` | Player 3 | PLAYER | `250.00000000 USDC` |

The wallet selector must be clearly identified as a simulation. It must not request private keys or integrate browser wallet extensions.

Staff users authenticate through server-side login, not by selecting a mock wallet.

## 5. Ticket Model

The MVP keeps the existing domain model:

- 6 distinct numbers;
- numbers from 1 through 60;
- canonical ascending order;
- deterministic combination validation;

## 6. Round Lifecycle

The round lifecycle remains:

```text
OPEN -> LOCKED -> DRAWING -> SETTLED
```

- `OPEN` accepts tickets.
- `LOCKED` freezes betting and binds the randomness commitment.
- `DRAWING` stores and verifies the winning combination.
- `SETTLED` calculates fees, payouts, rollover, and accounting entries.

Opening the next round is a separate operator action. Settlement is not conditional on any player claiming a prize.

## 7. Settlement and Claims

Settlement is the financial and accounting step that:

- closes the current round's betting;
- calculates protocol fees;
- calculates tier allocations;
- assigns winnings to player-owned prize records;
- updates rollover and vault projections;
- writes balanced ledger transactions.

Claim is a later player action and must not change the fact that settlement already occurred.

At settlement, a winning player amount is reserved and remains attributable to that wallet until claimed.

For the MVP:

- prizes do not expire;
- prizes remain in the simulation indefinitely;
- players may claim at a later date;
- each claim transaction is idempotent;
- repeated claim attempts return the existing successful result;
- claim movement is written to the ledger;
- claimed balances reduce the corresponding prize reserve and increase the player balance;
- a player may claim only their own prizes;
- claiming is not required to open the next round.

The implementation must define this claim behavior in the vault and ledger, rather than relying only on a `claimed` database flag.

## 8. Round Metrics

Global round metrics are available to operators and explicitly authorized staff, not to every player:

- current jackpot;
- protocol fees;
- tickets sold;
- draw history;
- settlement state;
- vault balances;
- rollover reserves.

The player dashboard shows player-owned balances, tickets, prizes, and public round results.

## 9. Audit Explorer

The MVP audit explorer is responsible for protocol evidence:

- ledger transactions;
- DEBIT/CREDIT legs;
- chain previous and entry hashes;
- transaction and round IDs;
- timestamps;
- simulated randomness seed and proof;
- winning numbers;
- invariant verification receipt.

Authentication events and administrative action logs are operational audit records outside the protocol ledger. They are not required in the MVP audit explorer.

## 10. Staff Bootstrap

The initial super-administrator is created once at application startup using protected local configuration.

Required properties or environment variables must be supplied at deployment time. The repository must not contain a default administrator password.

Bootstrap must:

- create the initial account only when absent;
- be idempotent;
- not overwrite an existing account;
- prevent removal or disabling of the last active super-administrator.

## 11. Architecture Decisions

- Hexagonal architecture remains mandatory.
- `domain` and `ports` remain framework-free.
- PostgreSQL is the runtime persistence layer.
- `LedgerPort` remains the append-only accounting ledger.
- `TokenVaultPort` represents synthetic balances.
- Round, ticket, identity, claim, and idempotency state remain separate concerns.
- `Instant.now()` and system randomness are not called in the domain.
- The 6/60 ticket model and permanent prize retention are MVP defaults.

## 12. Documentation Scope for the First Commit

The first documentation commit includes the complete `docs/` directory, including all existing Markdown and SVG documentation, plus these root-level files:

- `.gitignore`;
- `LICENSE`;
- `README.md`;
- this MVP decision document.

No application, persistence, API, or UI implementation is included in this first documentation stage.

## 13. Initial Runnable Demonstrator

The initial approval demonstrator is intentionally narrower than the complete MVP:

- It runs one deterministic round from the command line with synthetic players and in-memory vault and ledger adapters.
- It exercises ticket purchases, betting closure, deterministic draw verification, settlement, permanent prize reservation, rollover, and audit checks for the hash chain, double-entry balance, vault reconciliation, and round conservation.
- The demonstrator fixture uses a 10% protocol fee and a single prize tier for an exact six-number match. These values demonstrate the workflow only; they do not establish the final fee rate or prize-tier weights.
- It does not provide PostgreSQL persistence, a REST API, staff authentication, a browser dashboard, real wallet integration, or external network access.

This demonstrator must not be presented as the completed MVP or as a production-ready financial system. Later milestones remain subject to the product decisions in this document.
