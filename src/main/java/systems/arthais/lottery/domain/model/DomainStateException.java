package systems.arthais.lottery.domain.model;

public final class DomainStateException extends IllegalStateException {
    public DomainStateException(String message) {
        super(message);
    }
}
