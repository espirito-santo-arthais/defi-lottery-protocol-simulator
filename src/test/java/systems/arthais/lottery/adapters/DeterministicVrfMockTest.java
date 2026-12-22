package systems.arthais.lottery.adapters;

import org.junit.jupiter.api.Test;
import systems.arthais.lottery.adapters.out.mock.DeterministicVrfMock;
import systems.arthais.lottery.domain.vo.RoundId;
import systems.arthais.lottery.domain.vo.VrfProof;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeterministicVrfMockTest {
    @Test
    void verifiesRepeatableProofAndRejectsTampering() {
        DeterministicVrfMock randomness = new DeterministicVrfMock("TEST-SEED");
        RoundId roundId = new RoundId(1);
        String commitment = randomness.requestRandomness(roundId);
        VrfProof proof = randomness.fulfillRandomness(roundId, commitment);
        VrfProof altered = new VrfProof(
                proof.roundId(),
                proof.seed(),
                proof.roundSalt(),
                proof.requestCommitment(),
                proof.outputBytesHex(),
                "0".repeat(64),
                proof.winningCombination());

        assertTrue(randomness.verifyProof(proof));
        assertFalse(randomness.verifyProof(altered));
    }
}
