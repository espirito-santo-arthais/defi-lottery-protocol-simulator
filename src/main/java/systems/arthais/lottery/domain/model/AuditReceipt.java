package systems.arthais.lottery.domain.model;

import java.math.BigDecimal;
import java.util.Objects;

public record AuditReceipt(
        boolean passed,
        boolean hashChainValid,
        boolean doubleEntryBalanced,
        boolean vaultBalancesReconciled,
        BigDecimal conservationDelta,
        String ledgerHeadHash,
        int transactionsVerified) {

    public AuditReceipt {
        Objects.requireNonNull(conservationDelta, "conservationDelta");
        Objects.requireNonNull(ledgerHeadHash, "ledgerHeadHash");
        if (transactionsVerified < 0) {
            throw new IllegalArgumentException("Transaction count must not be negative");
        }
    }
}
