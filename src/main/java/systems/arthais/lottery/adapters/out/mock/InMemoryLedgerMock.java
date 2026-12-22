package systems.arthais.lottery.adapters.out.mock;

import systems.arthais.lottery.domain.model.LedgerEntry;
import systems.arthais.lottery.domain.model.LedgerLeg;
import systems.arthais.lottery.domain.service.HashChainService;
import systems.arthais.lottery.domain.vo.RoundId;
import systems.arthais.lottery.ports.out.LedgerPort;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class InMemoryLedgerMock implements LedgerPort {
    private final HashChainService hashChainService;
    private final List<LedgerEntry> entries = new ArrayList<>();
    private final Set<String> transactionIds = new HashSet<>();

    public InMemoryLedgerMock(HashChainService hashChainService) {
        this.hashChainService = Objects.requireNonNull(hashChainService, "hashChainService");
    }

    @Override
    public synchronized void appendTransaction(
            String transactionId,
            RoundId roundId,
            List<LedgerLeg> legs,
            Instant occurredAt) {
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(roundId, "roundId");
        Objects.requireNonNull(legs, "legs");
        Objects.requireNonNull(occurredAt, "occurredAt");
        if (transactionId.isBlank() || legs.isEmpty()) {
            throw new IllegalArgumentException("Ledger transaction must have an ID and at least one leg");
        }
        if (transactionIds.contains(transactionId)) {
            throw new IllegalArgumentException("Ledger transaction ID already exists");
        }

        Map<String, BigDecimal> deltasByToken = new HashMap<>();
        for (LedgerLeg leg : legs) {
            BigDecimal signedAmount = leg.type() == LedgerEntry.Type.DEBIT
                    ? leg.amount().value()
                    : leg.amount().value().negate();
            deltasByToken.merge(leg.amount().tokenSymbol(), signedAmount, BigDecimal::add);
        }
        if (deltasByToken.values().stream().anyMatch(delta -> delta.signum() != 0)) {
            throw new IllegalArgumentException("Ledger transaction must balance per token symbol");
        }

        List<LedgerEntry> pendingEntries = new ArrayList<>(legs.size());
        String previousHash = hashChainService.headHash(entries);
        long sequence = entries.size() + 1L;
        for (LedgerLeg leg : legs) {
            LedgerEntry entry = hashChainService.createEntry(
                    sequence++,
                    transactionId,
                    roundId,
                    leg,
                    occurredAt,
                    previousHash);
            pendingEntries.add(entry);
            previousHash = entry.entryHash();
        }
        entries.addAll(pendingEntries);
        transactionIds.add(transactionId);
    }

    @Override
    public synchronized List<LedgerEntry> findAllOrdered() {
        return List.copyOf(entries);
    }

    @Override
    public synchronized String headHash() {
        return hashChainService.headHash(entries);
    }
}
