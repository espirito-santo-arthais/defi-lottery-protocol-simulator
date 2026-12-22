package systems.arthais.lottery.domain.service;

import org.junit.jupiter.api.Test;
import systems.arthais.lottery.domain.model.Settlement;
import systems.arthais.lottery.domain.model.Ticket;
import systems.arthais.lottery.domain.vo.TicketCombination;
import systems.arthais.lottery.domain.vo.TokenAmount;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PayoutCalculatorTest {
    @Test
    void rollsTheNetPoolOverWhenThereIsNoJackpotWinner() {
        String token = "SIM-USDC";
        Settlement settlement = new PayoutCalculator().settle(
                List.of(
                        new Ticket(1, "0xSIM_PLAYER_001",
                                new TicketCombination(List.of(7, 8, 9, 10, 11, 12)),
                                TokenAmount.of("10", token)),
                        new Ticket(2, "0xSIM_PLAYER_002",
                                new TicketCombination(List.of(13, 14, 15, 16, 17, 18)),
                                TokenAmount.of("10", token))),
                new TicketCombination(List.of(1, 2, 3, 4, 5, 6)),
                new BigDecimal("0.10"));

        assertTrue(settlement.reservedPrizes().isZero());
        assertEquals(TokenAmount.of("2", token), settlement.protocolFee());
        assertEquals(TokenAmount.of("18", token), settlement.rollover());
    }
}
