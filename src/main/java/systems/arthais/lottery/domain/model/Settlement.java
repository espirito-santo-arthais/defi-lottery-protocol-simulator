package systems.arthais.lottery.domain.model;

import systems.arthais.lottery.domain.vo.TokenAmount;

import java.util.List;
import java.util.Objects;

public record Settlement(
        TokenAmount ticketSales,
        TokenAmount protocolFee,
        TokenAmount prizePool,
        TokenAmount reservedPrizes,
        TokenAmount rollover,
        List<TicketOutcome> ticketOutcomes) {

    public Settlement {
        Objects.requireNonNull(ticketSales, "ticketSales");
        Objects.requireNonNull(protocolFee, "protocolFee");
        Objects.requireNonNull(prizePool, "prizePool");
        Objects.requireNonNull(reservedPrizes, "reservedPrizes");
        Objects.requireNonNull(rollover, "rollover");
        ticketOutcomes = List.copyOf(ticketOutcomes);
        String symbol = ticketSales.tokenSymbol();
        if (!symbol.equals(protocolFee.tokenSymbol())
                || !symbol.equals(prizePool.tokenSymbol())
                || !symbol.equals(reservedPrizes.tokenSymbol())
                || !symbol.equals(rollover.tokenSymbol())) {
            throw new IllegalArgumentException("Settlement amounts must use the same token");
        }
        TokenAmount outcomesTotal = TokenAmount.zero(symbol);
        for (TicketOutcome outcome : ticketOutcomes) {
            if (!symbol.equals(outcome.reservedPrize().tokenSymbol())) {
                throw new IllegalArgumentException("Ticket outcomes must use the settlement token");
            }
            outcomesTotal = outcomesTotal.add(outcome.reservedPrize());
        }
        if (!ticketSales.subtract(protocolFee).equals(prizePool)
                || !prizePool.equals(reservedPrizes.add(rollover))
                || !reservedPrizes.equals(outcomesTotal)) {
            throw new IllegalArgumentException("Settlement amounts must conserve ticket sales");
        }
    }
}
