package io.github.oct8hacker.ledger.chain;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
public class ChainConfiguration {
    @Bean
    LedgerKeyProvider ledgerKeyProvider(Environment environment) {
        return new LedgerKeyProvider(environment.getProperty("LEDGER_HMAC_KEY"));
    }
}
