package systems.arthais.lottery.domain.model;

import systems.arthais.lottery.domain.vo.TokenAmount;

import java.util.Objects;

public record LedgerLeg(String accountId, LedgerEntry.Type type, TokenAmount amount) {
    public LedgerLeg {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(amount, "amount");
        if (accountId.isBlank() || amount.isZero()) {
            throw new IllegalArgumentException("Ledger account and amount must be valid");
        }
    }
}
