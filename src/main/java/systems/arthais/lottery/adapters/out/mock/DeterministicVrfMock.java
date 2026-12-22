package systems.arthais.lottery.adapters.out.mock;

import systems.arthais.lottery.domain.service.HashChainService;
import systems.arthais.lottery.domain.vo.RoundId;
import systems.arthais.lottery.domain.vo.TicketCombination;
import systems.arthais.lottery.domain.vo.VrfProof;
import systems.arthais.lottery.ports.out.RandomnessPort;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

public final class DeterministicVrfMock implements RandomnessPort {
    private static final long UINT32_RANGE = 1L << 32;
    private static final long ACCEPTED_UINT32_LIMIT =
            UINT32_RANGE - (UINT32_RANGE % TicketCombination.MAX_NUMBER);

    private final String masterSeed;

    public DeterministicVrfMock(String masterSeed) {
        Objects.requireNonNull(masterSeed, "masterSeed");
        if (masterSeed.isBlank() || masterSeed.contains(":")) {
            throw new IllegalArgumentException("Master seed must be non-blank and must not contain ':'");
        }
        this.masterSeed = masterSeed;
    }

    @Override
    public String requestRandomness(RoundId roundId) {
        Objects.requireNonNull(roundId, "roundId");
        String roundSalt = roundSalt(roundId);
        return HashChainService.sha256(roundId.value() + ":" + roundSalt);
    }

    @Override
    public VrfProof fulfillRandomness(RoundId roundId, String requestCommitment) {
        Objects.requireNonNull(roundId, "roundId");
        Objects.requireNonNull(requestCommitment, "requestCommitment");
        String roundSalt = roundSalt(roundId);
        String expectedCommitment = requestRandomness(roundId);
        if (!expectedCommitment.equals(requestCommitment)) {
            throw new IllegalArgumentException("Request commitment does not match the round");
        }

        String outputBytesHex = HashChainService.sha256(
                masterSeed + ":" + roundSalt + ":" + requestCommitment);
        TicketCombination winningCombination = deriveCombination(HexFormat.of().parseHex(outputBytesHex));
        String verificationHash = HashChainService.sha256(
                "VRF_PROOF_V1:" + masterSeed + ":" + roundSalt + ":"
                        + requestCommitment + ":" + outputBytesHex);
        return new VrfProof(
                roundId,
                masterSeed,
                roundSalt,
                requestCommitment,
                outputBytesHex,
                verificationHash,
                winningCombination);
    }

    @Override
    public boolean verifyProof(VrfProof proof) {
        Objects.requireNonNull(proof, "proof");
        if (!masterSeed.equals(proof.seed())) {
            return false;
        }
        try {
            VrfProof expected = fulfillRandomness(proof.roundId(), proof.requestCommitment());
            return expected.equals(proof);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private TicketCombination deriveCombination(byte[] outputBytes) {
        List<Integer> numbers = new ArrayList<>(TicketCombination.REQUIRED_NUMBERS);
        int counter = 0;
        while (numbers.size() < TicketCombination.REQUIRED_NUMBERS) {
            ByteBuffer counterBytes = ByteBuffer.allocate(Integer.BYTES).putInt(counter++);
            byte[] stream = sha256Bytes(concatenate(outputBytes, counterBytes.array()));
            for (int offset = 0; offset + Integer.BYTES <= stream.length
                    && numbers.size() < TicketCombination.REQUIRED_NUMBERS;
                 offset += Integer.BYTES) {
                long candidate = Integer.toUnsignedLong(ByteBuffer.wrap(stream, offset, Integer.BYTES).getInt());
                if (candidate >= ACCEPTED_UINT32_LIMIT) {
                    continue;
                }
                int number = (int) (candidate % TicketCombination.MAX_NUMBER) + 1;
                if (!numbers.contains(number)) {
                    numbers.add(number);
                }
            }
            if (counter == Integer.MAX_VALUE && numbers.size() < TicketCombination.REQUIRED_NUMBERS) {
                throw new IllegalStateException("Deterministic random stream exhausted");
            }
        }
        return new TicketCombination(numbers);
    }

    private byte[] concatenate(byte[] left, byte[] right) {
        byte[] combined = new byte[left.length + right.length];
        System.arraycopy(left, 0, combined, 0, left.length);
        System.arraycopy(right, 0, combined, left.length, right.length);
        return combined;
    }

    private byte[] sha256Bytes(byte[] value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private String roundSalt(RoundId roundId) {
        return "ROUND-" + roundId.value();
    }
}