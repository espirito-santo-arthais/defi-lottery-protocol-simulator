package systems.arthais.lottery.domain.model;

import systems.arthais.lottery.domain.vo.RoundId;
import systems.arthais.lottery.domain.vo.TokenAmount;

import java.time.Instant;
import java.util.Objects;

public record LedgerEntry(
        long sequence,
        String entryId,
        String transactionId,
        RoundId roundId,
        String accountId,
        Type type,
        TokenAmount amount,
        Instant occurredAt,
        String payload,
        String payloadHash,
        String previousHash,
        String entryHash) {

    public enum Type {
        DEBIT,
        CREDIT
    }

    public LedgerEntry {
        if (sequence <= 0) {
            throw new IllegalArgumentException("Ledger sequence must be positive");
        }
        Objects.requireNonNull(entryId, "entryId");
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(roundId, "roundId");
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(payload, "payload");
        Objects.requireNonNull(payloadHash, "payloadHash");
        Objects.requireNonNull(previousHash, "previousHash");
        Objects.requireNonNull(entryHash, "entryHash");
    }
}
