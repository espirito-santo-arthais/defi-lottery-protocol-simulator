package systems.arthais.lottery.domain.model;

import systems.arthais.lottery.domain.vo.TokenAmount;

import java.util.Objects;

public record TicketOutcome(long ticketId, String playerAddress, int matches, TokenAmount reservedPrize) {
    public TicketOutcome {
        if (ticketId <= 0 || matches < 0 || matches > 6) {
            throw new IllegalArgumentException("Invalid ticket outcome");
        }
        Objects.requireNonNull(playerAddress, "playerAddress");
        Objects.requireNonNull(reservedPrize, "reservedPrize");
    }
}
