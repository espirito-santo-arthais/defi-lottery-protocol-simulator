package systems.arthais.lottery.adapters.in.cli;

import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import systems.arthais.lottery.application.service.DemoResult;
import systems.arthais.lottery.application.service.LotterySimulationService;
import systems.arthais.lottery.domain.model.AuditReceipt;
import systems.arthais.lottery.domain.model.Settlement;
import systems.arthais.lottery.domain.vo.TokenAmount;

import java.util.TreeMap;

@Component
@ConditionalOnProperty(name = "lottery.demo.enabled", havingValue = "true")
public final class DemoRunner implements CommandLineRunner {
    private final LotterySimulationService simulationService;

    public DemoRunner(LotterySimulationService simulationService) {
        this.simulationService = simulationService;
    }

    @Override
    public void run(String... args) {
        DemoResult result = simulationService.runDemo();
        Settlement settlement = result.settlement();
        AuditReceipt audit = result.auditReceipt();

        System.out.println("DeFi Lottery Protocol Simulator - deterministic demo");
        System.out.println("Round state: " + simulationService.currentRound().state());
        System.out.println("Winning numbers: " + result.winningCombination().toCanonicalString());
        System.out.println("Tickets: " + result.ticketCount() + " | winners: " + result.winnerCount());
        System.out.println("Ticket sales: " + format(settlement.ticketSales()));
        System.out.println("Demo protocol fee (10%): " + format(settlement.protocolFee()));
        System.out.println("Reserved prizes: " + format(settlement.reservedPrizes()));
        System.out.println("Rollover: " + format(settlement.rollover()));
        System.out.println("Audit: " + (audit.passed() ? "PASS" : "FAIL"));
        System.out.println("  Hash chain: " + (audit.hashChainValid() ? "PASS" : "FAIL"));
        System.out.println("  Double-entry: " + (audit.doubleEntryBalanced() ? "PASS" : "FAIL"));
        System.out.println("  Vault reconciliation: " + (audit.vaultBalancesReconciled() ? "PASS" : "FAIL"));
        System.out.println("  Round conservation: "
                + (audit.conservationDelta().signum() == 0 ? "PASS" : "FAIL"));
        System.out.println("Ledger head: " + audit.ledgerHeadHash());
        System.out.println("Balances:");
        new TreeMap<>(result.displayedBalances()).forEach(
                (account, balance) -> System.out.println("  " + account + ": " + format(balance)));

        if (!audit.passed()) {
            throw new IllegalStateException("Demo completed with a failed protocol audit");
        }
    }

    private String format(TokenAmount amount) {
        return amount.value().toPlainString() + " " + amount.tokenSymbol();
    }
}
