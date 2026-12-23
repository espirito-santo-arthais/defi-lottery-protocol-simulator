# 02 - Domain Model & Protocol Invariants

## 1. Domain Overview

The domain core (`systems.arthais.lottery.domain`) encapsulates all business rules, financial arithmetic, state transitions, and accounting-ledger integrity rules of the DeFi Lottery Protocol Simulator. It has **zero dependencies** on Spring, persistence libraries, or simulated adapters.

> **Status — target domain contract (TO BE):** The rules below specify the intended MVP. The current CLI demonstrator implements only a subset, documented in [07 - Initial Runnable Demonstrator](./07-mvp-requirements-and-decisions.md#13-initial-runnable-demonstrator); in particular, its payout fixture has one six-match tier and it does not implement claims or multi-round rollover.

All monetary values are represented as immutable `TokenAmount` value objects backed by `java.math.BigDecimal` with a fixed precision scale of **8 decimal places** (`SCALE = 8`):

- **`RoundingMode.HALF_EVEN` (banker's rounding):** used for percentage-based fee and non-residual tier share calculations.
- **`RoundingMode.FLOOR` (truncated down to 8 decimals):** used for per-ticket payout division so distributed rewards never exceed the allocated tier share. Any sub-unit remainder (`dust`) is explicitly routed into the rollover reserve.

> **Determinism Mandate:** Core domain logic must never call `UUID.randomUUID()`, `Instant.now()`, or `Math.random()`. Identifiers and timestamps are passed in explicitly (e.g., monotonic sequences and an injected `java.time.Clock` from the application layer) to guarantee bit-for-bit replay equivalence.

## 2. Core Aggregates, Value Objects & Domain Services

### 2.1 Value Objects (`systems.arthais.lottery.domain.vo`)

- **`RoundId`**: Immutable, strongly typed deterministic positive monotonic identifier (`long`, starting at `1`) uniquely identifying a lottery round.
- **`TokenAmount`**: Immutable non-negative decimal amount (`BigDecimal`, `SCALE = 8`) paired with a synthetic token symbol (e.g., `SIM-USDC`).
  - Operations (`add`, `subtract`) **reject mismatched token symbols** with a domain validation error.
  - Enforces explicit percentage allocation (`HALF_EVEN`) and floor division (`FLOOR`) without silent precision loss.
  - Rejects negative results on subtraction (no implicit underflow).
- **`TicketCombination`**: Immutable, **sorted ascending (canonical order)** set of `k` distinct integers chosen from $[1, N]$ (default: `6` distinct numbers from `1` to `60`). Canonical sorting guarantees `[1, 2, 3, 4, 5, 6]` and `[6, 5, 4, 3, 2, 1]` are treated as identical combinations.
- **`VrfProof`**: Immutable record containing `roundId`, deterministic `seed`, `roundSalt`, `requestCommitment`, derived 32-byte `outputBytes`, and SHA-256 `verificationHash` returned by `RandomnessPort`. Canonical formulas (shared with [03 - Ports & Deterministic Mocks](./03-ports-and-mocks.md)):
  - `requestCommitment = SHA-256(roundId + ":" + roundSalt)`
  - `outputBytes = SHA-256(seed + ":" + roundSalt + ":" + requestCommitment)`
  - `verificationHash = SHA-256("VRF_PROOF_V1:" + seed + ":" + roundSalt + ":" + requestCommitment + ":" + hex(outputBytes))`

### 2.2 Entities & Aggregates (`systems.arthais.lottery.domain.model`)

- **`Round` (Aggregate Root)**:
  - Holds:
    - `roundId` (`RoundId`)
    - `state` (`RoundState`)
    - `ticketPrice` (`TokenAmount`)
    - `ticketSalesTotal` (`TokenAmount`, $B_r$ — total collected from new ticket purchases in round $r$)
    - `rolloverBalanceIn` (`TokenAmount`, $R_{r-1}$ — reserve carried in from round $r-1$)
    - `protocolFeeAmount` (`TokenAmount`, $F_r$ — protocol fee assessed strictly on $B_r$)
    - `netDistributablePool` (`TokenAmount`, $P_{\text{net}} = (B_r - F_r) + R_{r-1}$)
    - `prizesReservedTotal` (`TokenAmount`, winner allocations reserved for later claims)
    - `payoutsClaimedTotal` (`TokenAmount`, winner allocations transferred to player balances)
    - `rolloverBalanceOut` (`TokenAmount`, $R_r$ — no-winner allocations + rounding dust carried to round $r+1$)
    - `vrfRequestCommitment` (SHA-256 commitment recorded when entering `LOCKED`, matched on VRF callback)
    - `vrfProof` (`VrfProof`, assigned once when entering `DRAWING`)
    - `winningCombination` (`TicketCombination`, derived once when entering `DRAWING` and immutable thereafter)
    - `settledAt` (`Instant`, supplied by injected `Clock` when entering `SETTLED`)
  - Guards all state transitions and rejects ticket registrations outside the `OPEN` state.
- **`Ticket`**:
  - Represents a player entry: `ticketId` (deterministic monotonic ID), `roundId`, `playerAddress`, `combination` (`TicketCombination`), `paidAmount` (`TokenAmount`), `matchedCount` (`int`), `payoutAmount` (`TokenAmount`).
  - Player addresses are synthetic identifiers (e.g., `0xSIM_PLAYER_001`).
- **`PrizeTier`**:
  - Defines reward distribution rules per match count (e.g., `6` matches = Jackpot, `5` matches = Tier 2, `4` matches = Tier 3), its weight $w_i$ ($\sum w_i = 1.00$), and whether it is the designated residual tier (default: Jackpot) or relies on `splitDust` rollover.
- **`LedgerEntry` (Double-Entry Record)**:
  - Single immutable debit **or** credit leg grouped by a shared `transactionId`: `entryId`, `transactionId`, `roundId`, `accountId`, `entryType` (`DEBIT` | `CREDIT`), `tokenSymbol`, `amount` (`TokenAmount`), `occurredAt` (`Instant`), `payload`, `payloadHash`, `previousHash`, `entryHash`.
  - Every `transactionId` MUST contain strictly positive legs whose `DEBIT` and `CREDIT` sums balance to `0.00000000` **per token symbol**.
- **`AuditReceipt`**:
  - Immutable verifiable summary (anchored by `ledgerHeadHash`) produced for a round or multi-round range containing `checkedAt`, `roundRange`, `ledgerHeadHash`, `conservationDelta`, `doubleEntryDeltas` (`Map<String, TokenAmount>` per token symbol), `hashChainValid`, `vaultBalancesReconciled`, and `passed`.

### 2.3 Domain Services (`systems.arthais.lottery.domain.service`)

- **`PayoutCalculator`**: Implements fee calculation, exact residual-safe tier splitting, floor division per ticket, and dust accounting (Section 4).
- **`RolloverPolicy`**: Computes `rolloverBalanceOut` ($R_r$) from no-winner tier allocations, per-ticket floor dust, and any residual split dust. Unclaimed winner prizes remain reserved and do not roll over.
- **`HashChainService`**: Computes canonical UTF-8 payload serialization and chained SHA-256 hashes for `LedgerEntry` verification (Invariant 3).

## 3. Round Finite State Machine (`systems.arthais.lottery.domain.statemachine`)

A `Round` enforces a strict, forward-only finite state machine validated by `RoundStateTransitionValidator`. Backward transitions, repeated transitions, or skipped states throw `DomainStateException` (defined in `systems.arthais.lottery.domain.statemachine`).

![Round State Machine Diagram](./round-state-machine.svg)

[Open SVG in full size](./round-state-machine.svg)

| Current State | Allowed Operation | Preconditions | Side Effects / State Invariants | Next State |
| :--- | :--- | :--- | :--- | :--- |
| `OPEN` | `registerTicket(...)` | `amount == ticketPrice` (same symbol); valid `TicketCombination`; unique `ticketId` | Appends ticket; increments `ticketSalesTotal` ($B_r$) | `OPEN` |
| `OPEN` | `closeBetting()` | Round cutoff condition met (time via `Clock` or ticket threshold) | Freezes ticket set; generates and records `vrfRequestCommitment` | `LOCKED` |
| `LOCKED` | `applyVrfResult(VrfProof)` | Valid `VrfProof` matching `vrfRequestCommitment` | Stores `vrfProof`; derives and freezes `winningCombination` (immutable from this point on) | `DRAWING` |
| `DRAWING` | `settlePayouts(...)` | Winning counts computed; tier splits balanced ($\sum S_i + \text{splitDust}_r = P_{\text{net}}$); ledger transaction balanced | Computes $F_r$, $P_{\text{net}}$, per-ticket payouts, dust, and $R_r$; sets `settledAt` via `Clock` | `SETTLED` |
| `SETTLED` | Read-only queries & audit | Terminal immutable state | No mutations permitted; any write attempt throws `DomainStateException` | — |

## 4. Prize Allocation & Rollover Mathematics

For any round $r$, let:

- $B_r$ = Total new ticket sales collected in round $r$ (`ticketSalesTotal`).
- $R_{r-1}$ = Rollover reserve carried in from round $r-1$ (`rolloverBalanceIn`), with $R_0 \ge 0$ explicitly configured at simulator genesis (default: $R_0 = 0.00000000$).
- $P_{\text{gross}} = B_r + R_{r-1}$ = Gross pool available in round $r$.

### 4.1 Fee and Net Pool Split

1. **Protocol Fee ($F_r$):** Calculated strictly on new ticket sales $B_r$ (never double-taxing prior rollovers):

$$
F_r = \text{round}_{\text{HALF\_EVEN}}(B_r \times \text{feeRate})
$$

2. **Net Distributable Pool ($P_{\text{net}}$):**

$$
P_{\text{net}} = (B_r - F_r) + R_{r-1}
$$

### 4.2 Exact Tier Distribution, Residual & Dust Handling

Each configured `PrizeTier` $i \in \{1, \dots, T\}$ has a weight $w_i$ such that $\sum_{i=1}^{T} w_i = 1.00$.

Because rounding every tier independently with `HALF_EVEN` can cause $\sum S_i \neq P_{\text{net}}$ (creating or destroying sub-unit value), tier shares are allocated as follows:

1. Compute every tier share with **`FLOOR` to 8 decimals**:

$$
S_i = \lfloor P_{\text{net}} \times w_i \rfloor_{8\text{ decimals}}
$$

2. Capture any exact split remainder (`splitDust`):

$$
\text{splitDust}_r = P_{\text{net}} - \sum_{i=1}^{T} S_i \quad (\ge 0)
$$

This guarantees $\sum_{i=1}^{T} S_i + \text{splitDust}_r \equiv P_{\text{net}}$ exactly to 8 decimal places—zero value can ever be created or lost.

3. For each tier $i$ with $m_i$ winning tickets:
   - **If $m_i > 0$ (Winners exist):**

$$
\text{payoutPerTicket}_i = \left\lfloor \frac{S_i}{m_i} \right\rfloor_{8\text{ decimals}}
$$

$$
\text{dust}_i = S_i - (\text{payoutPerTicket}_i \times m_i) \quad (\ge 0)
$$

   - **If $m_i = 0$ (No Winner):** the entire allocation $S_i$ rolls over ($\text{payoutPerTicket}_i = 0$).
   - **If $m_i > 0$ (Winners exist):** per-ticket allocations are reserved for the winners when the round settles. A later claim transfers a player's reserved amount to their balance; unclaimed prizes do not expire and are not rolled into another round.

4. **Reserved Prizes and Rollover Out ($R_r$):**

$$
\text{PrizesReserved}_r = \sum_{i:\,m_i > 0} (\text{payoutPerTicket}_i \times m_i)
$$

$$
R_r = \sum_{i:\,m_i = 0} S_i + \sum_{i:\,m_i > 0} \text{dust}_i + \text{splitDust}_r
$$

Unclaimed reserved prizes remain liabilities in the vault and are not part of $R_r$. Implementations may alternatively add $\text{splitDust}_r$ directly into the Jackpot tier share $S_{\text{jackpot}}$ before step 3; either policy preserves exact conservation as long as it is consistent across all rounds.

## 5. System Invariants (Automated Verification)

Every commit and simulation milestone must pass automated invariant tests under `src/test/java/systems/arthais/lottery/invariants` asserting the following rules across any sequence of $N$ simulated rounds:

### Invariant 1: Conservation of Funds (Zero Value Creation / Leakage)

Across all rounds $1 \dots N$, the initial genesis reserve plus total synthetic tokens deposited by players must equal total prizes claimed, outstanding reserved prizes, cumulative protocol fees collected, and the active rollover reserve held for round $N+1$:

$$
R_0 + \sum_{r=1}^{N} B_r = \sum_{r=1}^{N} \text{PrizesClaimed}_r + \text{OutstandingPrizeReserve}_N + \sum_{r=1}^{N} F_r + R_N
$$

*(With default empty genesis, $R_0 = 0.00000000$.)*

### Invariant 2: Double-Entry Ledger Zero-Sum

For every `transactionId` recorded in `LedgerPort` (and globally across the full ledger), the sum of `DEBIT` legs equals the sum of `CREDIT` legs **per token symbol**:

$$
\sum \text{DebitEntries} - \sum \text{CreditEntries} = 0.00000000
$$

### Invariant 3: Hash-Chain Integrity (`HashChainService`)

- **Genesis Anchor:** For the first entry $e_0$, `e_0.previousHash` MUST equal the fixed 64-character zero hex string `"0".repeat(64)`.
- **Canonical Payload Serialization:** `e_k.payload` MUST be encoded in `UTF-8` as `LEDGER_V1|{entryId}|{transactionId}|{roundId}|{accountId}|{entryType}|{tokenSymbol}|{amountPlain8}|{occurredAtIsoUtc}` (no `|` permitted inside field values), with `BigDecimal.toPlainString()` scaled to `8` and ISO-8601 UTC `Instant.toString()`. See [04 - File-Backed Persistence & Double-Entry Ledger](./04-persistence-and-ledger.md) for the planned record framing, recovery, and validation flow.
- **Chain Verification:** For every `LedgerEntry` $e_k$ ($k \ge 0$), recomputing:

$$
\text{SHA-256}(e_k.\text{previousHash} \parallel e_k.\text{payload}) = e_k.\text{entryHash}
$$

and asserting $e_k.\text{previousHash} = e_{k-1}.\text{entryHash}$ (for $k \ge 1$) must hold. Any mutation, deletion, or reordering of historical ledger rows invalidates the chain.

### Invariant 4: Deterministic Replay Equivalence

Given an identical initial reserve $R_0$, deterministic `RoundId`/`TicketId` sequence, injected `Clock`, ticket sequence, and `DeterministicVrfMock` seed sequence, re-running a multi-round simulation produces **bit-for-bit identical** winning numbers, payouts, dust allocations, rollover balances, and final ledger head hash.

### Invariant 5: State Monotonicity & Immutability

- No ticket can be added after `OPEN`.
- `vrfRequestCommitment` cannot be modified after entering `LOCKED`.
- `vrfProof` and `winningCombination` are set exactly once on entering `DRAWING` and cannot be modified **during** or **after** `DRAWING`.
- No `SETTLED` round can mutate any field or transition back to an earlier state.
