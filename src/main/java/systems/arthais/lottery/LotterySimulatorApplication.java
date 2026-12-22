package systems.arthais.lottery;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import systems.arthais.lottery.adapters.out.mock.DeterministicVrfMock;
import systems.arthais.lottery.adapters.out.mock.InMemoryLedgerMock;
import systems.arthais.lottery.adapters.out.mock.InMemoryTokenVaultMock;
import systems.arthais.lottery.application.service.LotterySimulationService;
import systems.arthais.lottery.domain.service.HashChainService;
import systems.arthais.lottery.domain.service.PayoutCalculator;
import systems.arthais.lottery.ports.out.LedgerPort;
import systems.arthais.lottery.ports.out.RandomnessPort;
import systems.arthais.lottery.ports.out.TokenVaultPort;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

@SpringBootApplication
public class LotterySimulatorApplication {
    public static void main(String[] args) {
        SpringApplication.run(LotterySimulatorApplication.class, args);
    }

    @Bean
    Clock simulationClock() {
        return Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    }

    @Bean
    HashChainService hashChainService() {
        return new HashChainService();
    }

    @Bean
    PayoutCalculator payoutCalculator() {
        return new PayoutCalculator();
    }

    @Bean
    RandomnessPort randomnessPort() {
        return new DeterministicVrfMock("LOCAL-DEMO-SEED-V1");
    }

    @Bean
    TokenVaultPort tokenVaultPort() {
        return new InMemoryTokenVaultMock();
    }

    @Bean
    LedgerPort ledgerPort(HashChainService hashChainService) {
        return new InMemoryLedgerMock(hashChainService);
    }

    @Bean
    LotterySimulationService lotterySimulationService(
            TokenVaultPort tokenVaultPort,
            RandomnessPort randomnessPort,
            LedgerPort ledgerPort,
            PayoutCalculator payoutCalculator,
            HashChainService hashChainService,
            Clock simulationClock) {
        return new LotterySimulationService(
                tokenVaultPort,
                randomnessPort,
                ledgerPort,
                payoutCalculator,
                hashChainService,
                simulationClock);
    }
}
