package systems.arthais.lottery.application.service;

import systems.arthais.lottery.domain.model.AuditReceipt;
import systems.arthais.lottery.domain.model.LedgerEntry;
import systems.arthais.lottery.domain.model.LedgerLeg;
import systems.arthais.lottery.domain.model.Round;
import systems.arthais.lottery.domain.model.RoundState;
import systems.arthais.lottery.domain.model.Settlement;
import systems.arthais.lottery.domain.model.Ticket;
import systems.arthais.lottery.domain.service.HashChainService;
import systems.arthais.lottery.domain.service.PayoutCalculator;
import systems.arthais.lottery.domain.vo.RoundId;
import systems.arthais.lottery.domain.vo.TicketCombination;
import systems.arthais.lottery.domain.vo.TokenAmount;
import systems.arthais.lottery.domain.vo.VrfProof;
import systems.arthais.lottery.ports.in.AuditUseCase;
import systems.arthais.lottery.ports.in.BettingUseCase;
import systems.arthais.lottery.ports.in.RoundManagementUseCase;
import systems.arthais.lottery.ports.out.LedgerPort;
import systems.arthais.lottery.ports.out.RandomnessPort;
import systems.arthais.lottery.ports.out.TokenVaultPort;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

public final class LotterySimulationService implements
        RoundManagementUseCase, BettingUseCase, AuditUseCase {
    public static final String TOKEN_SYMBOL = "SIM-USDC";
    public static final String PLAYER_ONE = "0xSIM_PLAYER_001";
    public static final String PLAYER_TWO = "0xSIM_PLAYER_002";

    private static final String GENESIS_ACCOUNT = "VAULT_GENESIS";
    private static final String ROUND_POOL_PREFIX = "VAULT_ROUND_POOL:";
    private static final String TREASURY_ACCOUNT = "VAULT_PROTOCOL_TREASURY";
    private static final String ROLLOVER_ACCOUNT = "VAULT_ROLLOVER_RESERVE";
    private static final String PRIZE_RESERVE_PREFIX = "VAULT_PLAYER_PRIZES:";
    private static final BigDecimal DEMO_FEE_RATE = new BigDecimal("0.10");
    private static final TokenAmount PLAYER_ONE_FUNDING = TokenAmount.of("1000", TOKEN_SYMBOL);
    private static final TokenAmount PLAYER_TWO_FUNDING = TokenAmount.of("500", TOKEN_SYMBOL);
    private static final TokenAmount INITIAL_FUNDING = PLAYER_ONE_FUNDING.add(PLAYER_TWO_FUNDING);
    private static final TokenAmount TICKET_PRICE = TokenAmount.of("10", TOKEN_SYMBOL);

    private final TokenVaultPort vault;
    private final RandomnessPort randomness;
    private final LedgerPort ledger;
    private final PayoutCalculator payoutCalculator;
    private final HashChainService hashChainService;
    private final Clock clock;

    private Round round;
    private boolean demoRun;

    public LotterySimulationService(
            TokenVaultPort vault,
            RandomnessPort randomness,
            LedgerPort ledger,
            PayoutCalculator payoutCalculator,
            HashChainService hashChainService,
            Clock clock) {
        this.vault = Objects.requireNonNull(vault, "vault");
        this.randomness = Objects.requireNonNull(randomness, "randomness");
        this.ledger = Objects.requireNonNull(ledger, "ledger");
        this.payoutCalculator = Objects.requireNonNull(payoutCalculator, "payoutCalculator");
        this.hashChainService = Objects.requireNonNull(hashChainService, "hashChainService");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public DemoResult runDemo() {
        if (demoRun) {
            throw new IllegalStateException("A simulation service instance can run the demo only once");
        }
        demoRun = true;
        seedAccounts();
        RoundId roundId = new RoundId(1);
        openRound(roundId, TICKET_PRICE);

        placeBet(1, PLAYER_ONE, new TicketCombination(List.of(4, 20, 23, 46, 49, 55)));
        placeBet(2, PLAYER_TWO, new TicketCombination(List.of(7, 14, 21, 28, 35, 42)));
        closeBetting();
        VrfProof proof = executeDraw();
        Settlement settlement = settleRound();
        AuditReceipt receipt = verifyRound();

        long winnerCount = settlement.ticketOutcomes().stream()
                .filter(outcome -> !outcome.reservedPrize().isZero())
                .count();
        return new DemoResult(
                proof,
                settlement,
                receipt,
                round.tickets().size(),
                Math.toIntExact(winnerCount),
                displayedBalances());
    }

    @Override
    public Round openRound(RoundId roundId, TokenAmount ticketPrice) {
        if (round != null) {
            throw new IllegalStateException("This demonstration supports one round per run");
        }
        String poolAccount = roundPoolAccount(roundId);
        vault.createAccount(poolAccount, TokenAmount.zero(ticketPrice.tokenSymbol()));
        round = new Round(roundId, ticketPrice);
        return round;
    }

    @Override
    public Ticket placeBet(long ticketId, String playerAddress, TicketCombination combination) {
        requireRound();
        Ticket ticket = new Ticket(ticketId, playerAddress, combination, round.ticketPrice());
        round.validateTicket(ticket);
        String transactionId = String.format(Locale.ROOT, "TX-BET-%08d", ticketId);
        transferAndRecord(
                transactionId,
                round.id(),
                playerAddress,
                roundPoolAccount(round.id()),
                ticket.paidAmount());
        round.registerTicket(ticket);
        return ticket;
    }

    @Override
    public void closeBetting() {
        requireRound();
        round.closeBetting(randomness.requestRandomness(round.id()));
    }

    @Override
    public VrfProof executeDraw() {
        requireRound();
        VrfProof result = randomness.fulfillRandomness(round.id(), round.requestCommitment());
        if (!randomness.verifyProof(result)) {
            throw new IllegalStateException("Deterministic VRF proof verification failed");
        }
        round.applyVrfResult(result);
        return result;
    }

    @Override
    public Settlement settleRound() {
        requireRound();
        if (round.state() != RoundState.DRAWING) {
            throw new IllegalStateException("Only a drawn round can be settled");
        }
        Settlement settlement = payoutCalculator.settle(
                round.tickets(),
                round.winningCombination(),
                DEMO_FEE_RATE);
        String poolAccount = roundPoolAccount(round.id());

        if (!settlement.protocolFee().isZero()) {
            transferAndRecord(
                    String.format(Locale.ROOT, "TX-ROUND-FEE-%08d", round.id().value()),
                    round.id(),
                    poolAccount,
                    TREASURY_ACCOUNT,
                    settlement.protocolFee());
        }
        Map<String, TokenAmount> prizesByPlayer = new TreeMap<>();
        settlement.ticketOutcomes().stream()
                .filter(outcome -> !outcome.reservedPrize().isZero())
                .forEach(outcome -> prizesByPlayer.merge(
                        outcome.playerAddress(),
                        outcome.reservedPrize(),
                        TokenAmount::add));
        prizesByPlayer.forEach((player, prize) -> transferAndRecord(
                String.format(Locale.ROOT, "TX-PRIZE-%08d-%s", round.id().value(), shortPlayerId(player)),
                round.id(),
                poolAccount,
                prizeReserveAccount(player),
                prize));
        if (!settlement.rollover().isZero()) {
            transferAndRecord(
                    String.format(Locale.ROOT, "TX-ROLLOVER-%08d", round.id().value()),
                    round.id(),
                    poolAccount,
                    ROLLOVER_ACCOUNT,
                    settlement.rollover());
        }
        round.settle(settlement);
        return settlement;
    }

    @Override
    public AuditReceipt verifyRound() {
        requireRound();
        if (round.state() != RoundState.SETTLED) {
            throw new IllegalStateException("Round audit requires a settled round");
        }
        List<LedgerEntry> entries = ledger.findAllOrdered();
        boolean hashChainValid = hashChainService.verify(entries);
        hashChainValid = hashChainValid && hashChainService.headHash(entries).equals(ledger.headHash());
        boolean doubleEntryBalanced = verifyDoubleEntry(entries);
        boolean vaultBalancesReconciled = verifyVaultBalances(entries);
        Settlement settlement = round.settlement();
        BigDecimal conservationDelta = settlement.ticketSales().value()
                .subtract(settlement.protocolFee().value())
                .subtract(settlement.reservedPrizes().value())
                .subtract(settlement.rollover().value());
        boolean passed = hashChainValid
                && doubleEntryBalanced
                && vaultBalancesReconciled
                && conservationDelta.signum() == 0;
        Set<String> transactions = entries.stream()
                .map(LedgerEntry::transactionId)
                .collect(Collectors.toSet());
        return new AuditReceipt(
                passed,
                hashChainValid,
                doubleEntryBalanced,
                vaultBalancesReconciled,
                conservationDelta,
                ledger.headHash(),
                transactions.size());
    }

    public Round currentRound() {
        requireRound();
        return round;
    }

    private void seedAccounts() {
        vault.createAccount(GENESIS_ACCOUNT, INITIAL_FUNDING);
        vault.createAccount(PLAYER_ONE, TokenAmount.zero(TOKEN_SYMBOL));
        vault.createAccount(PLAYER_TWO, TokenAmount.zero(TOKEN_SYMBOL));
        vault.createAccount(TREASURY_ACCOUNT, TokenAmount.zero(TOKEN_SYMBOL));
        vault.createAccount(ROLLOVER_ACCOUNT, TokenAmount.zero(TOKEN_SYMBOL));
        vault.createAccount(prizeReserveAccount(PLAYER_ONE), TokenAmount.zero(TOKEN_SYMBOL));
        vault.createAccount(prizeReserveAccount(PLAYER_TWO), TokenAmount.zero(TOKEN_SYMBOL));
        transferAndRecord("TX-GENESIS-PLAYER-001", new RoundId(1), GENESIS_ACCOUNT, PLAYER_ONE, PLAYER_ONE_FUNDING);
        transferAndRecord("TX-GENESIS-PLAYER-002", new RoundId(1), GENESIS_ACCOUNT, PLAYER_TWO, PLAYER_TWO_FUNDING);
    }

    private void transferAndRecord(
            String transactionId,
            RoundId roundId,
            String fromAccount,
            String toAccount,
            TokenAmount amount) {
        vault.transfer(transactionId, fromAccount, toAccount, amount);
        ledger.appendTransaction(
                transactionId,
                roundId,
                List.of(
                        new LedgerLeg(fromAccount, LedgerEntry.Type.DEBIT, amount),
                        new LedgerLeg(toAccount, LedgerEntry.Type.CREDIT, amount)),
                clock.instant());
    }

    private boolean verifyDoubleEntry(List<LedgerEntry> entries) {
        Map<String, Map<String, BigDecimal>> deltas = new HashMap<>();
        for (LedgerEntry entry : entries) {
            BigDecimal signedAmount = entry.type() == LedgerEntry.Type.DEBIT
                    ? entry.amount().value()
                    : entry.amount().value().negate();
            deltas.computeIfAbsent(entry.transactionId(), ignored -> new HashMap<>())
                    .merge(entry.amount().tokenSymbol(), signedAmount, BigDecimal::add);
        }
        return !deltas.isEmpty()
                && deltas.values().stream()
                        .allMatch(byToken -> byToken.values().stream().allMatch(delta -> delta.signum() == 0));
    }

    private boolean verifyVaultBalances(List<LedgerEntry> entries) {
        Map<String, BigDecimal> expectedBalances = new HashMap<>();
        expectedBalances.put(GENESIS_ACCOUNT, INITIAL_FUNDING.value());
        for (LedgerEntry entry : entries) {
            BigDecimal signedAmount = entry.type() == LedgerEntry.Type.CREDIT
                    ? entry.amount().value()
                    : entry.amount().value().negate();
            expectedBalances.merge(entry.accountId(), signedAmount, BigDecimal::add);
        }
        for (Map.Entry<String, BigDecimal> account : expectedBalances.entrySet()) {
            if (vault.getBalance(account.getKey(), TOKEN_SYMBOL).value().compareTo(account.getValue()) != 0) {
                return false;
            }
        }
        return true;
    }

    private Map<String, TokenAmount> displayedBalances() {
        Map<String, TokenAmount> balances = new TreeMap<>();
        balances.put(PLAYER_ONE, vault.getBalance(PLAYER_ONE, TOKEN_SYMBOL));
        balances.put(PLAYER_TWO, vault.getBalance(PLAYER_TWO, TOKEN_SYMBOL));
        balances.put(TREASURY_ACCOUNT, vault.getBalance(TREASURY_ACCOUNT, TOKEN_SYMBOL));
        balances.put(ROLLOVER_ACCOUNT, vault.getBalance(ROLLOVER_ACCOUNT, TOKEN_SYMBOL));
        balances.put(prizeReserveAccount(PLAYER_ONE), vault.getBalance(prizeReserveAccount(PLAYER_ONE), TOKEN_SYMBOL));
        balances.put(prizeReserveAccount(PLAYER_TWO), vault.getBalance(prizeReserveAccount(PLAYER_TWO), TOKEN_SYMBOL));
        return Map.copyOf(balances);
    }

    private String shortPlayerId(String playerAddress) {
        return playerAddress.substring(playerAddress.length() - 3);
    }

    private String roundPoolAccount(RoundId roundId) {
        return ROUND_POOL_PREFIX + roundId.value();
    }

    private String prizeReserveAccount(String playerAddress) {
        return PRIZE_RESERVE_PREFIX + playerAddress;
    }

    private void requireRound() {
        if (round == null) {
            throw new IllegalStateException("Open a round before invoking this operation");
        }
    }
}
