package systems.arthais.lottery.domain.service;

import systems.arthais.lottery.domain.model.LedgerEntry;
import systems.arthais.lottery.domain.model.LedgerLeg;
import systems.arthais.lottery.domain.vo.RoundId;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class HashChainService {
    public static final String GENESIS_HASH = "0".repeat(64);

    public LedgerEntry createEntry(
            long sequence,
            String transactionId,
            RoundId roundId,
            LedgerLeg leg,
            Instant occurredAt,
            String previousHash) {
        Objects.requireNonNull(leg, "leg");
        String entryId = String.format(Locale.ROOT, "LEDGER-%08d", sequence);
        String payload = canonicalPayload(entryId, transactionId, roundId, leg, occurredAt);
        String payloadHash = sha256(payload);
        String entryHash = sha256(previousHash + payload);
        return new LedgerEntry(
                sequence,
                entryId,
                transactionId,
                roundId,
                leg.accountId(),
                leg.type(),
                leg.amount(),
                occurredAt,
                payload,
                payloadHash,
                previousHash,
                entryHash);
    }

    public boolean verify(List<LedgerEntry> entries) {
        Objects.requireNonNull(entries, "entries");
        String expectedPreviousHash = GENESIS_HASH;
        long expectedSequence = 1;
        for (LedgerEntry entry : entries) {
            if (entry.sequence() != expectedSequence
                    || !expectedPreviousHash.equals(entry.previousHash())) {
                return false;
            }
            LedgerLeg leg = new LedgerLeg(entry.accountId(), entry.type(), entry.amount());
            String expectedPayload = canonicalPayload(
                    entry.entryId(), entry.transactionId(), entry.roundId(), leg, entry.occurredAt());
            if (!expectedPayload.equals(entry.payload())
                    || !sha256(expectedPayload).equals(entry.payloadHash())
                    || !sha256(expectedPreviousHash + expectedPayload).equals(entry.entryHash())) {
                return false;
            }
            expectedPreviousHash = entry.entryHash();
            expectedSequence++;
        }
        return true;
    }

    public String headHash(List<LedgerEntry> entries) {
        Objects.requireNonNull(entries, "entries");
        return entries.isEmpty() ? GENESIS_HASH : entries.getLast().entryHash();
    }

    public static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private String canonicalPayload(
            String entryId,
            String transactionId,
            RoundId roundId,
            LedgerLeg leg,
            Instant occurredAt) {
        validateField(entryId);
        validateField(transactionId);
        validateField(leg.accountId());
        validateField(leg.amount().tokenSymbol());
        return String.format(Locale.ROOT, "LEDGER_V1|%s|%s|%d|%s|%s|%s|%s|%s",
                entryId,
                transactionId,
                roundId.value(),
                leg.accountId(),
                leg.type(),
                leg.amount().tokenSymbol(),
                leg.amount().value().toPlainString(),
                occurredAt.toString());
    }

    private void validateField(String value) {
        if (value.contains("|")) {
            throw new IllegalArgumentException("Ledger payload fields must not contain '|'");
        }
    }
}
