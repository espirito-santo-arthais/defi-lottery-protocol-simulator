package systems.arthais.lottery.domain.vo;

import java.util.Objects;

public record VrfProof(
        RoundId roundId,
        String seed,
        String roundSalt,
        String requestCommitment,
        String outputBytesHex,
        String verificationHash,
        TicketCombination winningCombination) {

    public VrfProof {
        Objects.requireNonNull(roundId, "roundId");
        Objects.requireNonNull(seed, "seed");
        Objects.requireNonNull(roundSalt, "roundSalt");
        Objects.requireNonNull(requestCommitment, "requestCommitment");
        Objects.requireNonNull(outputBytesHex, "outputBytesHex");
        Objects.requireNonNull(verificationHash, "verificationHash");
        Objects.requireNonNull(winningCombination, "winningCombination");
        if (seed.isBlank() || roundSalt.isBlank()) {
            throw new IllegalArgumentException("Seed and round salt must not be blank");
        }
        if (requestCommitment.length() != 64 || outputBytesHex.length() != 64
                || verificationHash.length() != 64) {
            throw new IllegalArgumentException("VRF hashes must contain 64 hexadecimal characters");
        }
        if (seed.contains(":") || roundSalt.contains(":")) {
            throw new IllegalArgumentException("Seed and round salt must not contain ':'");
        }
    }
}
