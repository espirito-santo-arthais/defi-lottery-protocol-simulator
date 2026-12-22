package systems.arthais.lottery;

import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import static org.junit.jupiter.api.Assertions.assertTrue;

class LotterySimulatorApplicationTest {
    @Test
    void startsSpringContextWithoutExternalServices() {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(LotterySimulatorApplication.class)
                .web(WebApplicationType.NONE)
                .properties("spring.main.banner-mode=off")
                .run()) {
            assertTrue(context.isActive());
        }
    }
}
