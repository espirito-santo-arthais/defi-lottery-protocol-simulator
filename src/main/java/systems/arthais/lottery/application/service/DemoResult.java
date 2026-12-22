package systems.arthais.lottery.application.service;

import systems.arthais.lottery.domain.model.AuditReceipt;
import systems.arthais.lottery.domain.model.Settlement;
import systems.arthais.lottery.domain.vo.TicketCombination;
import systems.arthais.lottery.domain.vo.TokenAmount;
import systems.arthais.lottery.domain.vo.VrfProof;

import java.util.Map;
import java.util.Objects;

public record DemoResult(
        VrfProof proof,
        Settlement settlement,
        AuditReceipt auditReceipt,
        int ticketCount,
        int winnerCount,
        Map<String, TokenAmount> displayedBalances) {

    public DemoResult {
        Objects.requireNonNull(proof, "proof");
        Objects.requireNonNull(settlement, "settlement");
        Objects.requireNonNull(auditReceipt, "auditReceipt");
        displayedBalances = Map.copyOf(displayedBalances);
        if (ticketCount < 0 || winnerCount < 0 || winnerCount > ticketCount) {
            throw new IllegalArgumentException("Invalid demo counts");
        }
    }

    public TicketCombination winningCombination() {
        return proof.winningCombination();
    }
}
