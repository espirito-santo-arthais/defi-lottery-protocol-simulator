package systems.arthais.lottery.domain.model;

import systems.arthais.lottery.domain.vo.TicketCombination;
import systems.arthais.lottery.domain.vo.TokenAmount;

import java.util.Objects;

public record Ticket(long id, String playerAddress, TicketCombination combination, TokenAmount paidAmount) {
    public Ticket {
        if (id <= 0) {
            throw new IllegalArgumentException("Ticket ID must be positive");
        }
        Objects.requireNonNull(playerAddress, "playerAddress");
        Objects.requireNonNull(combination, "combination");
        Objects.requireNonNull(paidAmount, "paidAmount");
        if (playerAddress.isBlank() || paidAmount.isZero()) {
            throw new IllegalArgumentException("Player address and paid amount must be valid");
        }
    }
}
