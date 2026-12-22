package systems.arthais.lottery.ports.in;

import systems.arthais.lottery.domain.model.Round;
import systems.arthais.lottery.domain.model.Settlement;
import systems.arthais.lottery.domain.vo.RoundId;
import systems.arthais.lottery.domain.vo.TokenAmount;
import systems.arthais.lottery.domain.vo.VrfProof;

public interface RoundManagementUseCase {
    Round openRound(RoundId roundId, TokenAmount ticketPrice);

    void closeBetting();

    VrfProof executeDraw();

    Settlement settleRound();
}