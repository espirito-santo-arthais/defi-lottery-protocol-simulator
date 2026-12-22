package systems.arthais.lottery.domain.model;

import systems.arthais.lottery.domain.vo.RoundId;
import systems.arthais.lottery.domain.vo.TicketCombination;
import systems.arthais.lottery.domain.vo.TokenAmount;
import systems.arthais.lottery.domain.vo.VrfProof;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class Round {
    private final RoundId id;
    private final TokenAmount ticketPrice;
    private final List<Ticket> tickets = new ArrayList<>();
    private RoundState state = RoundState.OPEN;
    private String requestCommitment;
    private VrfProof vrfProof;
    private TicketCombination winningCombination;
    private Settlement settlement;

    public Round(RoundId id, TokenAmount ticketPrice) {
        this.id = Objects.requireNonNull(id, "id");
        this.ticketPrice = Objects.requireNonNull(ticketPrice, "ticketPrice");
        if (ticketPrice.isZero()) {
            throw new IllegalArgumentException("Ticket price must be positive");
        }
    }

    public void validateTicket(Ticket ticket) {
        Objects.requireNonNull(ticket, "ticket");
        requireState(RoundState.OPEN, "Tickets can only be registered while the round is open");
        if (!ticketPrice.equals(ticket.paidAmount())) {
            throw new IllegalArgumentException("Ticket payment must equal the round ticket price");
        }
        if (tickets.stream().anyMatch(existing -> existing.id() == ticket.id())) {
            throw new IllegalArgumentException("Ticket ID already exists in this round");
        }
    }

    public void registerTicket(Ticket ticket) {
        validateTicket(ticket);
        tickets.add(ticket);
    }

    public void closeBetting(String commitment) {
        requireState(RoundState.OPEN, "Only an open round can be locked");
        if (commitment == null || commitment.isBlank()) {
            throw new IllegalArgumentException("Randomness commitment must not be blank");
        }
        requestCommitment = commitment;
        state = RoundState.LOCKED;
    }

    public void applyVrfResult(VrfProof proof) {
        requireState(RoundState.LOCKED, "Only a locked round can receive a draw");
        Objects.requireNonNull(proof, "proof");
        if (!id.equals(proof.roundId()) || !requestCommitment.equals(proof.requestCommitment())) {
            throw new IllegalArgumentException("VRF proof does not match the round commitment");
        }
        vrfProof = proof;
        winningCombination = proof.winningCombination();
        state = RoundState.DRAWING;
    }

    public void settle(Settlement settlement) {
        requireState(RoundState.DRAWING, "Only a drawn round can be settled");
        Objects.requireNonNull(settlement, "settlement");
        if (!ticketSales().equals(settlement.ticketSales())) {
            throw new IllegalArgumentException("Settlement sales do not match registered tickets");
        }
        if (settlement.ticketOutcomes().size() != tickets.size()) {
            throw new IllegalArgumentException("Settlement must contain one outcome per ticket");
        }
        for (int index = 0; index < tickets.size(); index++) {
            Ticket ticket = tickets.get(index);
            var outcome = settlement.ticketOutcomes().get(index);
            if (ticket.id() != outcome.ticketId()
                    || !ticket.playerAddress().equals(outcome.playerAddress())
                    || ticket.combination().matches(winningCombination) != outcome.matches()
                    || (outcome.matches() != TicketCombination.REQUIRED_NUMBERS
                            && !outcome.reservedPrize().isZero())) {
                throw new IllegalArgumentException("Settlement ticket outcomes do not match the round");
            }
        }
        this.settlement = settlement;
        state = RoundState.SETTLED;
    }

    public TokenAmount ticketSales() {
        TokenAmount total = TokenAmount.zero(ticketPrice.tokenSymbol());
        for (Ticket ticket : tickets) {
            total = total.add(ticket.paidAmount());
        }
        return total;
    }

    public RoundId id() {
        return id;
    }

    public TokenAmount ticketPrice() {
        return ticketPrice;
    }

    public List<Ticket> tickets() {
        return List.copyOf(tickets);
    }

    public RoundState state() {
        return state;
    }

    public String requestCommitment() {
        return requestCommitment;
    }

    public TicketCombination winningCombination() {
        if (winningCombination == null) {
            throw new DomainStateException("Winning numbers are not available before the draw");
        }
        return winningCombination;
    }

    public VrfProof vrfProof() {
        if (vrfProof == null) {
            throw new DomainStateException("VRF proof is not available before the draw");
        }
        return vrfProof;
    }

    public Settlement settlement() {
        if (settlement == null) {
            throw new DomainStateException("Settlement is not available before the round is settled");
        }
        return settlement;
    }

    private void requireState(RoundState expected, String message) {
        if (state != expected) {
            throw new DomainStateException(message);
        }
    }
}
