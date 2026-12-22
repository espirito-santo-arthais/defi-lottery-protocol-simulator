package systems.arthais.lottery.application;

import org.junit.jupiter.api.Test;
import systems.arthais.lottery.adapters.out.mock.DeterministicVrfMock;
import systems.arthais.lottery.adapters.out.mock.InMemoryLedgerMock;
import systems.arthais.lottery.adapters.out.mock.InMemoryTokenVaultMock;
import systems.arthais.lottery.application.service.DemoResult;
import systems.arthais.lottery.application.service.LotterySimulationService;
import systems.arthais.lottery.domain.model.LedgerEntry;
import systems.arthais.lottery.domain.model.RoundState;
import systems.arthais.lottery.domain.service.HashChainService;
import systems.arthais.lottery.domain.service.PayoutCalculator;
import systems.arthais.lottery.domain.vo.TokenAmount;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LotterySimulationServiceTest {
    @Test
    void runsAndAuditsTheSameDeterministicRoundOnRepeatedRuns() {
        LotterySimulationService firstService = createService();
        DemoResult first = firstService.runDemo();
        DemoResult second = createService().runDemo();

        assertEquals(RoundState.SETTLED, firstService.currentRound().state());
        assertEquals(first.winningCombination(), second.winningCombination());
        assertEquals(first.proof(), second.proof());
        assertEquals(first.auditReceipt().ledgerHeadHash(), second.auditReceipt().ledgerHeadHash());
        assertTrue(first.auditReceipt().passed());
        assertTrue(first.auditReceipt().hashChainValid());
        assertTrue(first.auditReceipt().doubleEntryBalanced());
        assertTrue(first.auditReceipt().vaultBalancesReconciled());
        assertEquals(0, first.auditReceipt().conservationDelta().signum());
        assertEquals(2, first.ticketCount());
        assertEquals(1, first.winnerCount());
        assertEquals(TokenAmount.of("2", LotterySimulationService.TOKEN_SYMBOL),
                first.settlement().protocolFee());
        assertEquals(TokenAmount.of("18", LotterySimulationService.TOKEN_SYMBOL),
                first.settlement().reservedPrizes());
        assertTrue(first.settlement().rollover().isZero());
        assertEquals(6, first.auditReceipt().transactionsVerified());
        assertEquals(TokenAmount.of("18", LotterySimulationService.TOKEN_SYMBOL),
                first.displayedBalances().get("VAULT_PLAYER_PRIZES:" + LotterySimulationService.PLAYER_ONE));
    }

    @Test
    void hashChainRejectsRemovedLedgerEntries() {
        HashChainService hashChainService = new HashChainService();
        TestSimulation simulation = createServiceWithLedger(hashChainService);
        List<LedgerEntry> entries = simulation.runDemoEntries();

        assertTrue(hashChainService.verify(entries));
        assertFalse(hashChainService.verify(List.of(entries.getFirst(), entries.getLast())));
    }

    private LotterySimulationService createService() {
        HashChainService hashChainService = new HashChainService();
        return new LotterySimulationService(
                new InMemoryTokenVaultMock(),
                new DeterministicVrfMock("LOCAL-DEMO-SEED-V1"),
                new InMemoryLedgerMock(hashChainService),
                new PayoutCalculator(),
                hashChainService,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
    }

    private TestSimulation createServiceWithLedger(HashChainService hashChainService) {
        InMemoryLedgerMock ledger = new InMemoryLedgerMock(hashChainService);
        LotterySimulationService service = new LotterySimulationService(
                new InMemoryTokenVaultMock(),
                new DeterministicVrfMock("LOCAL-DEMO-SEED-V1"),
                ledger,
                new PayoutCalculator(),
                hashChainService,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
        return new TestSimulation(service, ledger);
    }

    private record TestSimulation(LotterySimulationService service, InMemoryLedgerMock ledger) {
        private List<LedgerEntry> runDemoEntries() {
            service.runDemo();
            return ledger.findAllOrdered();
        }
    }
}
