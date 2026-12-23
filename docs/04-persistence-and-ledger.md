# 04 - File-Backed Persistence & Double-Entry Ledger

## 1. Purpose and Status

> **Status — planned:** The current CLI demonstrator uses in-memory adapters. A durable file-backed store, crash recovery, and restart reconstruction are not implemented yet; they are the focus of the 11-session roadmap.

The planned adapter under `systems.arthais.lottery.adapters.out.persistence.file` will implement the append-only `LedgerPort` using Java file I/O. It will keep ledger correctness in the Java core rather than depending on database triggers. The core must run offline without PostgreSQL, Docker, or a network service.

The ledger is the source of truth for committed account movements. Balances are derived projections that can be rebuilt by replaying committed ledger transactions. A PostgreSQL adapter is planned for extension sessions 12–13; it must preserve the same port contract and must not replace application-level invariant checks.

## 2. Ledger Invariants

Every committed transaction must satisfy all of the following:

1. It contains at least one ledger leg, and every leg uses the same transaction ID.
2. Every amount is positive and uses the canonical token scale of eight decimal places.
3. For each token symbol independently, `sum(DEBIT) - sum(CREDIT) = 0.00000000`.
4. Entries have a strictly increasing sequence and valid `previousHash` links from the fixed genesis hash.
5. Each canonical payload and entry hash recomputes to the stored values.
6. A transaction ID cannot be committed twice with different contents.

Across each settlement, exact-scale arithmetic must also preserve the protocol conservation equation:

```text
R0 + sum(ticket sales) = sum(claims) + outstanding reserves + sum(fees) + final rollover
```

`HashChainService` provides hash-chain calculations. A hash chain is an integrity check, not a digital signature or proof of authorship.

## 3. Planned Journal Record Format

The on-disk format is versioned and deterministic. The implementation must specify and test:

- a fixed magic value and format version;
- explicit frame length and record type;
- monotonically increasing sequence number and transaction ID;
- canonical UTF-8 ledger payload using the existing `LEDGER_V1` field order;
- a CRC32C checksum for detecting accidental frame corruption;
- the SHA-256 payload and entry hashes, including the previous entry hash;
- a transaction commit marker so a multi-leg transaction is accepted as a unit.

The writer must serialize concurrent commits through one ordered commit path. It must not report a transaction as committed until its complete frame has been written and `FileChannel.force(true)` has been requested. The durability guarantees and filesystem assumptions must be documented and tested on the target environment.

The format should reject unsupported versions and unreasonable frame lengths before allocating memory. Fields must be encoded canonically; locale, platform line endings, and default character encodings must not affect hashes.

## 4. Crash Recovery and Balance Reconstruction

On startup, recovery scans the journal from the genesis position and validates framing, checksums, sequence numbers, commit markers, canonical payloads, per-token balancing, and hash-chain links before applying each committed transaction to the derived balance projection.

Recovery behavior is intentionally strict:

- An incomplete or uncommitted final frame may be discarded or truncated back to the last valid committed offset.
- A complete frame with a bad checksum, invalid commit marker, invalid sequence, unbalanced transaction, or broken hash link must stop recovery with a clear error and byte offset.
- Corruption in the middle of the journal must never be silently skipped or treated as a harmless torn tail.
- Rebuilding the same committed journal must produce identical balances and the same ledger head hash.

Fault-injection tests will interrupt representative writes at byte offsets, restart the store, and verify that recovery either restores the last committed state or explicitly reports corruption. The test suite must distinguish a torn final write from damage to committed history.

## 5. Atomicity and Concurrency

The journal frame is the atomic unit of ledger persistence. All legs of a transaction become visible together only after a valid commit marker is durable. Derived balances are updated only after commit; after a crash, they are rebuilt from committed entries rather than trusted as an independent source of truth.

The first implementation targets a single application process with a serialized writer. Concurrent settlement commands must produce a linearizable committed history, deterministic transaction ordering, and no lost or duplicated movements. Cross-process writers and distributed consensus are explicitly out of scope.

Idempotency keys and transaction IDs must be checked before commit. A retry with the same ID and identical canonical contents returns the original result; reuse with different contents fails with an explicit conflict.

## 6. Deterministic Replay and Audit

Simulation inputs must be explicit: initial state, command order, seed sequence, and injected clock values. Replaying the same input must reproduce the same round outcomes, ledger entries, and head hash.

The replay debugger will compare two runs and report the first divergent command or ledger record, including the expected and actual state/hash. Audit output must include the final ledger head, per-token balance reconciliation, double-entry deltas, and protocol conservation delta.

## 7. Verification Plan

The planned acceptance suite includes:

| Test area | Required evidence |
|---|---|
| Record codec | Canonical round trips, format-version handling, length limits, checksum rejection |
| Append and restart | Ordered sequences, atomic multi-leg commits, idempotent retry, identical head after restart |
| Recovery | Incomplete-tail handling, byte-offset fault injection, explicit mid-log corruption failure |
| Accounting | Zero-sum transactions per token and exact scale-8 conservation across settlements |
| Concurrency | No lost updates; recorded history is linearizable under concurrent settlement commands |
| Replay and fuzzing | At least 1,000 seeded simulation runs, identical replay hashes, first-divergence diagnostics |
| Scale | Recovery and chain verification measurements on ledgers with at least 10,000 entries |

These are planned targets, not current test results. PostgreSQL schema, triggers, JPA mappings, and database-specific atomicity tests are not part of the 11-session core plan.
