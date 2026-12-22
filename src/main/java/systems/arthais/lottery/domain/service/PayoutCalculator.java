package systems.arthais.lottery.domain.service;

import systems.arthais.lottery.domain.model.Settlement;
import systems.arthais.lottery.domain.model.Ticket;
import systems.arthais.lottery.domain.model.TicketOutcome;
import systems.arthais.lottery.domain.vo.TicketCombination;
import systems.arthais.lottery.domain.vo.TokenAmount;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class PayoutCalculator {
    public Settlement settle(
            List<Ticket> tickets,
            TicketCombination winningCombination,
            BigDecimal feeRate) {
        Objects.requireNonNull(tickets, "tickets");
        Objects.requireNonNull(winningCombination, "winningCombination");
        Objects.requireNonNull(feeRate, "feeRate");
        if (feeRate.signum() < 0 || feeRate.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("Fee rate must be between zero and one");
        }
        if (tickets.isEmpty()) {
            throw new IllegalArgumentException("A round must contain tickets before settlement");
        }

        String tokenSymbol = tickets.getFirst().paidAmount().tokenSymbol();
        TokenAmount sales = TokenAmount.zero(tokenSymbol);
        for (Ticket ticket : tickets) {
            if (!tokenSymbol.equals(ticket.paidAmount().tokenSymbol())) {
                throw new IllegalArgumentException("All tickets must use the same token");
            }
            sales = sales.add(ticket.paidAmount());
        }

        TokenAmount fee = sales.multiply(feeRate, RoundingMode.HALF_EVEN);
        TokenAmount prizePool = sales.subtract(fee);
        long winnerCount = tickets.stream()
                .filter(ticket -> ticket.combination().matches(winningCombination)
                        == TicketCombination.REQUIRED_NUMBERS)
                .count();

        TokenAmount prizePerWinner = winnerCount == 0
                ? TokenAmount.zero(tokenSymbol)
                : prizePool.divide(winnerCount, RoundingMode.FLOOR);
        TokenAmount reservedPrizes = prizePerWinner.multiply(BigDecimal.valueOf(winnerCount), RoundingMode.UNNECESSARY);
        TokenAmount rollover = prizePool.subtract(reservedPrizes);

        List<TicketOutcome> outcomes = new ArrayList<>(tickets.size());
        for (Ticket ticket : tickets) {
            int matches = ticket.combination().matches(winningCombination);
            TokenAmount prize = matches == TicketCombination.REQUIRED_NUMBERS
                    ? prizePerWinner
                    : TokenAmount.zero(tokenSymbol);
            outcomes.add(new TicketOutcome(ticket.id(), ticket.playerAddress(), matches, prize));
        }

        return new Settlement(sales, fee, prizePool, reservedPrizes, rollover, outcomes);
    }
}
