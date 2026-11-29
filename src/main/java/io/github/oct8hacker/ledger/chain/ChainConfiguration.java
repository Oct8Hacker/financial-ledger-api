package io.github.oct8hacker.ledger.chain;

import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
public class ChainConfiguration {
    @Bean
    LedgerKeyProvider ledgerKeyProvider(Environment environment) {
        return new LedgerKeyProvider(environment.getProperty("LEDGER_HMAC_KEY"));
    }
    @Bean
    CheckpointStore checkpointStore(
            @Value("${LEDGER_CHECKPOINT_DIR:/var/lib/ledger-checkpoints/records}") String directory) {
        return new CheckpointStore(Path.of(directory));
    }
}
