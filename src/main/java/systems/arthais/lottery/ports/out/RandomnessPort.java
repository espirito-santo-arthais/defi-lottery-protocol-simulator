package systems.arthais.lottery.ports.out;

import systems.arthais.lottery.domain.vo.RoundId;
import systems.arthais.lottery.domain.vo.VrfProof;

public interface RandomnessPort {
    String requestRandomness(RoundId roundId);

    VrfProof fulfillRandomness(RoundId roundId, String requestCommitment);

    boolean verifyProof(VrfProof proof);
}