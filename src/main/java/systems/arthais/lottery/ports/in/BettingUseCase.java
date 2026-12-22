package systems.arthais.lottery.ports.in;

import systems.arthais.lottery.domain.model.Ticket;
import systems.arthais.lottery.domain.vo.TicketCombination;

public interface BettingUseCase {
    Ticket placeBet(long ticketId, String playerAddress, TicketCombination combination);
}