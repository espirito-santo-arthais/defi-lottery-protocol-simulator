package systems.arthais.lottery.ports.out;

import systems.arthais.lottery.domain.model.LedgerEntry;
import systems.arthais.lottery.domain.model.LedgerLeg;
import systems.arthais.lottery.domain.vo.RoundId;

import java.time.Instant;
import java.util.List;

public interface LedgerPort {
    void appendTransaction(String transactionId, RoundId roundId, List<LedgerLeg> legs, Instant occurredAt);

    List<LedgerEntry> findAllOrdered();

    String headHash();
}