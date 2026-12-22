package systems.arthais.lottery.domain.vo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

public record TokenAmount(BigDecimal value, String tokenSymbol) implements Comparable<TokenAmount> {
    public static final int SCALE = 8;

    public TokenAmount {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(tokenSymbol, "tokenSymbol");
        if (tokenSymbol.isBlank()) {
            throw new IllegalArgumentException("Token symbol must not be blank");
        }
        value = value.setScale(SCALE, RoundingMode.UNNECESSARY);
        if (value.signum() < 0) {
            throw new IllegalArgumentException("Token amount must not be negative");
        }
    }

    public static TokenAmount of(String value, String tokenSymbol) {
        return new TokenAmount(new BigDecimal(value), tokenSymbol);
    }

    public static TokenAmount zero(String tokenSymbol) {
        return of("0", tokenSymbol);
    }

    public TokenAmount add(TokenAmount other) {
        requireSameToken(other);
        return new TokenAmount(value.add(other.value), tokenSymbol);
    }

    public TokenAmount subtract(TokenAmount other) {
        requireSameToken(other);
        BigDecimal result = value.subtract(other.value);
        if (result.signum() < 0) {
            throw new IllegalArgumentException("Token amount subtraction would be negative");
        }
        return new TokenAmount(result, tokenSymbol);
    }

    public TokenAmount multiply(BigDecimal multiplier, RoundingMode roundingMode) {
        Objects.requireNonNull(multiplier, "multiplier");
        Objects.requireNonNull(roundingMode, "roundingMode");
        return new TokenAmount(value.multiply(multiplier).setScale(SCALE, roundingMode), tokenSymbol);
    }

    public TokenAmount divide(long divisor, RoundingMode roundingMode) {
        if (divisor <= 0) {
            throw new IllegalArgumentException("Divisor must be positive");
        }
        Objects.requireNonNull(roundingMode, "roundingMode");
        return new TokenAmount(value.divide(BigDecimal.valueOf(divisor), SCALE, roundingMode), tokenSymbol);
    }

    public boolean isZero() {
        return value.signum() == 0;
    }

    @Override
    public int compareTo(TokenAmount other) {
        requireSameToken(other);
        return value.compareTo(other.value);
    }

    private void requireSameToken(TokenAmount other) {
        Objects.requireNonNull(other, "other");
        if (!tokenSymbol.equals(other.tokenSymbol)) {
            throw new IllegalArgumentException("Token symbols must match");
        }
    }
}
