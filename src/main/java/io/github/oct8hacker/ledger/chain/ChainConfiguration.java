package io.github.oct8hacker.ledger.chain;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
public class ChainConfiguration {
    @Bean
    Clock ledgerClock() {
        return Clock.systemUTC();
    }

    @Bean
    LedgerKeyProvider ledgerKeyProvider(Environment environment) {
        return new LedgerKeyProvider(environment.getProperty("LEDGER_HMAC_KEY"));
    }
}
