package systems.arthais.lottery.domain.vo;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TokenAmountTest {
    @Test
    void keepsEightDecimalPlacesAndAddsAmounts() {
        TokenAmount amount = TokenAmount.of("1.2", "SIM-USDC")
                .add(TokenAmount.of("0.00000001", "SIM-USDC"));

        assertEquals(new BigDecimal("1.20000001"), amount.value());
    }

    @Test
    void rejectsExcessPrecisionAndNegativeSubtraction() {
        assertThrows(ArithmeticException.class, () -> TokenAmount.of("0.000000001", "SIM-USDC"));
        assertThrows(
                IllegalArgumentException.class,
                () -> TokenAmount.of("1", "SIM-USDC").subtract(TokenAmount.of("2", "SIM-USDC")));
    }

    @Test
    void roundsFeeHalfEvenAndPayoutsDown() {
        TokenAmount amount = TokenAmount.of("1.00000005", "SIM-USDC");

        assertEquals(
                new BigDecimal("0.10000000"),
                amount.multiply(new BigDecimal("0.1"), RoundingMode.HALF_EVEN).value());
        assertEquals(
                new BigDecimal("0.33333335"),
                TokenAmount.of("1.00000005", "SIM-USDC").divide(3, RoundingMode.FLOOR).value());
    }
}
