package systems.arthais.lottery.domain.vo;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TicketCombinationTest {
    @Test
    void canonicalizesOrderAndCountsMatches() {
        TicketCombination combination = new TicketCombination(List.of(6, 5, 4, 3, 2, 1));

        assertEquals("01,02,03,04,05,06", combination.toCanonicalString());
        assertEquals(6, combination.matches(new TicketCombination(List.of(1, 2, 3, 4, 5, 6))));
    }

    @Test
    void rejectsDuplicatesAndNumbersOutsideTheRange() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new TicketCombination(List.of(1, 2, 3, 4, 5, 5)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new TicketCombination(List.of(0, 2, 3, 4, 5, 6)));
    }
}
