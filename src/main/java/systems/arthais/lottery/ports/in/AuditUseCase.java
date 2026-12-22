package systems.arthais.lottery.ports.in;

import systems.arthais.lottery.domain.model.AuditReceipt;

public interface AuditUseCase {
    AuditReceipt verifyRound();
}