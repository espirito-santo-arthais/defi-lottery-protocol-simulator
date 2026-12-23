# 05 - File-Ledger Implementation Roadmap

## 1. Delivery Goal and Current State

> **Status — planned:** This roadmap describes future work, not completed features. The repository currently contains a runnable single-round CLI demonstrator, domain and value-object code, a payout calculator, `HashChainService`, an in-memory ledger, and focused tests. It does not yet contain a durable file store, WAL, crash recovery, concurrent settlement engine, or replay debugger.

The 19-session roadmap is split into an 11-session core and an 8-session extension phase. The core builds a local, deterministic, file-backed ledger in Java. The ledger store is the primary engineering contribution; settlement concurrency and deterministic replay validate that store. The extension phase adds the previously proposed database adapter, API, UI, and protocol features after the core is reliable.

The core must run offline with Java 21, Maven dependencies already present in the local cache, and a writable local filesystem. PostgreSQL, database triggers, REST, staff authentication, and a browser dashboard are deferred extensions and are not required for core correctness.

## 2. Definition of Success

The project succeeds when the planned file-backed `LedgerPort`:

- writes versioned canonical records in an append-only journal;
- commits all legs of a balanced transaction as one atomic frame;
- validates frame lengths, checksums, sequence numbers, canonical payloads, and SHA-256 chain links;
- reconstructs committed balances and the same ledger head after restart;
- handles an incomplete final write without accepting partial transactions, while failing explicitly on corruption in committed history;
- preserves zero-sum double-entry accounting per token and exact scale-8 fund conservation;
- produces a linearizable committed history under concurrent settlement commands;
- replays seeded simulations bit-for-bit and reports the first divergence;
- passes a seeded suite of at least 1,000 simulation runs and recovery fault-injection tests.

These are acceptance targets for future work, not claims about the current demonstrator. The extension phase additionally aims to provide a conformance-tested PostgreSQL adapter, a local REST/API and dashboard layer, multi-token pools, Merkle inclusion proofs, and cross-component chaos testing with audit export.

## 3. Core Session Plan (1–11)

Each session is estimated at approximately 3–4 hours. The 11-session core is about 40 hours; the 8-session extension phase is about 29.5 hours, for roughly 70 hours total if all phases are approved and completed. Every session should leave the project building offline and add focused tests before expanding the scope.

### Session 1 — Baseline and Acceptance Contracts (~3h)

**Goal:** Establish a reliable baseline from the existing CLI and define the durable-store contract.

**Work:**
- Run and preserve the existing test suite and deterministic demo output.
- Specify the transaction, sequence, canonical encoding, recovery, and idempotency invariants.
- Define the accounting acceptance equations and expected replay artifacts.
- Add test fixtures for a small representative ledger and a multi-round simulation.

**Exit check:** Existing behavior remains green; acceptance tests state the target behavior without implying that file persistence already exists.

### Session 2 — Canonical Journal Record Format (~3.5h)

**Goal:** Define a deterministic, versioned on-disk record format.

**Work:**
- Specify magic bytes, format version, frame length, record type, sequence number, transaction ID, and canonical payload.
- Preserve the existing `LEDGER_V1` payload and fixed scale-8 monetary representation.
- Add CRC32C frame checksums and SHA-256 payload/entry chaining.
- Bound frame sizes and reject unsupported versions before allocating large buffers.

**Exit check:** Codec round-trip, canonical byte-for-byte output, length-limit, version, checksum, and hash tests pass.

### Session 3 — Append-Only Writer and Atomic Transactions (~4h)

**Goal:** Persist a balanced multi-leg transaction as one recoverable unit.

**Work:**
- Implement a Java NIO writer using framed transaction records and an explicit commit marker.
- Serialize commits through one ordered writer path.
- Request durable flush with `FileChannel.force(true)` before acknowledging success.
- Reject unbalanced batches and conflicting transaction-ID reuse before commit.

**Exit check:** A transaction is either fully visible after reopening or absent; no partial set of legs is accepted as committed.

### Session 4 — Startup Recovery and Corruption Handling (~4h)

**Goal:** Rebuild valid state deterministically after interruption.

**Work:**
- Scan the journal from genesis and validate framing, checksums, commit markers, sequence, balances, and hashes.
- Recover from an incomplete final frame by returning to the last committed offset.
- Fail with a clear error and byte offset for corruption in committed history.
- Reconstruct ledger-derived balances and the chain head from committed records.

**Exit check:** Restart tests recover the same balances/head; incomplete tails do not create partial transactions; mid-log corruption is never silently skipped.

### Session 5 — File-Backed Port Adapter and Idempotency (~3.5h)

**Goal:** Connect the durable store to the existing hexagonal ports.

**Work:**
- Implement the planned file-backed `LedgerPort` adapter without leaking file I/O into the domain.
- Keep the in-memory adapter available for fast unit tests.
- Define durable transaction-ID retry behavior: identical retry returns the prior result; altered contents fail explicitly.
- Verify ordered reads, round filtering, restart behavior, and balance reconciliation.

**Exit check:** Application code uses the port contract and can run against either in-memory or file-backed ledger adapters.

### Session 6 — Settlement and Conservation (~4h)

**Goal:** Exercise durable commits with complete settlement flows.

**Work:**
- Integrate settlement, rollover, prize reserves, claims, fees, and ledger batches.
- Enforce `sum(DEBIT) - sum(CREDIT) = 0.00000000` independently for every token symbol.
- Verify `R0 + sales = claims + outstanding reserves + fees + final rollover` using exact `BigDecimal` scale-8 arithmetic.
- Cover zero-winner rounds, ties, dust, and repeated idempotent claims.

**Exit check:** Settlement commits atomically and every focused accounting scenario has a passing audit receipt.

### Session 7 — Concurrent and Linearizable Settlement (~4h)

**Goal:** Verify correctness when settlement-related commands overlap.

**Work:**
- Define deterministic serialization and locking rules for the initial single-process store.
- Exercise concurrent transfers, claims, and settlement requests.
- Add a linearizability checker that compares observed histories with valid sequential histories.
- Verify there are no lost updates, duplicate commits, or invariant violations.

**Exit check:** Stress tests produce a valid linearizable history with all balances and ledger invariants intact.

### Session 8 — Deterministic Replay and First-Divergence Debugger (~3.5h)

**Goal:** Make a simulation reproducible and explain where two runs diverge.

**Work:**
- Capture explicit initial state, command order, seed sequence, and injected clock values.
- Replay the same input against a fresh store and compare canonical records and final hashes.
- Report the first divergent command or ledger entry with expected and actual state/hash.
- Keep system time, unseeded randomness, and locale-dependent serialization out of the replay path.

**Exit check:** Identical inputs produce identical outcomes and hashes; a deliberately changed input reports the first divergence.

### Session 9 — Seeded Fuzzing and Crash Fault Injection (~4h)

**Goal:** Test accounting and recovery beyond hand-written examples.

**Work:**
- Run at least 1,000 deterministic seeded simulations covering tiny amounts, ties, zero-winner streaks, and rollover.
- Interrupt representative journal writes at byte offsets and reopen the store.
- Distinguish an incomplete final write from corruption of a previously committed record.
- Verify conservation, zero-sum entries, chain integrity, and deterministic replay for every accepted run.

**Exit check:** All generated scenarios either recover to a valid committed state or fail explicitly; no invalid state receives a passing audit.

### Session 10 — Offline Audit and Operations CLI (~3h)

**Goal:** Make journal state inspectable without a database or web service.

**Work:**
- Add commands to inspect the head, list transactions, verify the chain, reconcile balances, and replay a run.
- Export a deterministic ledger-only JSON/CSV report with an offline verification path.
- Keep outputs deterministic and avoid exposing local secrets or personal data.

**Exit check:** A clean machine with cached Maven dependencies can verify an exported bundle offline.

### Session 11 — End-to-End Hardening and Performance (~3.5h)

**Goal:** Validate the complete core and document operational limits.

**Work:**
- Run the complete offline test suite, seeded simulations, restart tests, and fault-injection matrix.
- Measure recovery and full-chain verification on journals with at least 10,000 entries.
- Document single-process assumptions, filesystem durability caveats, format versioning, and recovery procedures.
- Keep browser UI and database integration out of the core critical path; implement them in extension sessions 12–19.

**Exit check:** The CLI, file-backed ledger, recovery, auditing, and replay workflow build and pass offline from a clean checkout with cached dependencies.

## 4. Extension Sessions (12–19)

These sessions follow the 11-session core. They broaden the application without making the custom Java ledger depend on PostgreSQL. Database and web adapters must implement the existing ports; accounting, serialization, and integrity rules remain enforced and tested in Java.

### Session 12 — PostgreSQL Adapter and Schema (~4h)

**Goal:** Add a second persistence adapter for comparison and deployment flexibility.

**Work:**
- Add versioned schema migrations and exact `NUMERIC(28, 8)` columns.
- Implement PostgreSQL ledger and token-vault adapters behind the existing ports.
- Add database constraints/triggers only as defense in depth, not as the sole enforcement of ledger invariants.
- Run shared adapter conformance tests against both the file store and PostgreSQL.

**Exit check:** Both adapters pass the same ledger contract tests; the offline file-backed core still works without PostgreSQL.

### Session 13 — Application Services and Database Atomicity (~4h)

**Goal:** Complete multi-round use-case orchestration across the adapters.

**Work:**
- Wire round management, betting, claims, and audit services with injected clocks and deterministic ID sources.
- For the PostgreSQL adapter, commit operational state, vault projection, idempotency records, and ledger changes in one database transaction.
- Preserve the file-backed implementation's journal-frame atomicity and recovery behavior.
- Test rollbacks, retries, rollover carry-over, and reconciliation after restart.

**Exit check:** Faults do not leave partial settlements in either adapter, and application results satisfy the same invariants.

### Session 14 — Local REST API and Error Contracts (~3.5h)

**Goal:** Expose application use cases through a thin, offline HTTP adapter.

**Work:**
- Add DTOs and endpoints for rounds, bets, settlement, audit, and balances.
- Map failures to RFC 7807 problem responses.
- Support idempotency keys and validate numeric inputs without floating-point conversion.
- Keep HTTP and framework dependencies outside the domain and ports.

**Exit check:** API integration tests cover success, validation, conflicts, retries, and audit responses.

### Session 15 — Local Identity and Authorization (~3.5h)

**Goal:** Add separate simulated player and staff contexts for the optional web application.

**Work:**
- Implement mock-wallet selection without real wallet keys or signatures.
- Add local staff authentication and capability-based authorization for administrative actions.
- Keep identity and operational audit data separate from protocol ledger entries.
- Test privilege boundaries, session handling, and safe local bootstrap.

**Exit check:** Player and staff actions are isolated and unauthorized operations are rejected.

### Session 16 — Offline Dashboard and End-to-End Tests (~4h)

**Goal:** Provide a local interface for operating the simulator and inspecting its evidence.

**Work:**
- Build an offline dashboard with no external CDN or runtime network dependency.
- Show rounds, balances, ledger legs, hash-chain status, recovery status, and replay diagnostics.
- Add deterministic demo/seed commands and browser end-to-end tests.
- Keep the dashboard an adapter; all state changes go through application ports.

**Exit check:** A clean local run can demonstrate a round and verify its ledger through the UI and CLI.

### Session 17 — Multi-Token Pools and Fee Policies (~3.5h)

**Goal:** Extend settlement to isolated synthetic-token pools.

**Work:**
- Add independent pools and vault accounting for tokens such as `SIM-USDC` and `SIM-ETH`.
- Introduce pluggable flat and volume-tiered fee policies.
- Keep all zero-sum and conservation checks isolated per token.
- Add deterministic boundary and rollover tests.

**Exit check:** Mixed-token scenarios never cancel balances across symbols and replay identically.

### Session 18 — Merkle Ticket Inclusion Proofs (~3.5h)

**Goal:** Provide compact evidence that tickets were fixed at betting close.

**Work:**
- Define canonical ticket-leaf encoding and deterministic SHA-256 Merkle construction.
- Commit the root when a round locks.
- Generate and verify inclusion proofs without changing the existing ledger hash-chain contract.
- Test altered, omitted, duplicated, and reordered tickets.

**Exit check:** Valid ticket proofs verify against the locked root; changed ticket sets fail verification.

### Session 19 — Cross-Component Chaos and Audit Export (~3.5h)

**Goal:** Validate recovery and audit evidence across the complete application.

**Work:**
- Exercise file-write interruption, corrupt journal records, oracle failures, invalid VRF retries, insufficient balances, and PostgreSQL rollback.
- Verify the system either recovers to a valid committed state or fails explicitly.
- Extend the audit bundle to include rounds, tickets, VRF proofs, both persistence adapters, and invariant receipts; verify it with a standalone offline tool.
- Document which failures are recoverable and which require operator intervention.

**Exit check:** The offline verifier reproduces the audit result, and injected failures never produce a false passing receipt.

Multi-process storage writers and distributed consensus remain out of scope. The 8 extension sessions are additional planned work, not features of the initial core delivery.
