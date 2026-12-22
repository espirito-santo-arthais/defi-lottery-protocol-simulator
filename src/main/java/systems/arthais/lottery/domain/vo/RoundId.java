package systems.arthais.lottery.domain.vo;

public record RoundId(long value) {
    public RoundId {
        if (value <= 0) {
            throw new IllegalArgumentException("Round ID must be positive");
        }
    }
}
