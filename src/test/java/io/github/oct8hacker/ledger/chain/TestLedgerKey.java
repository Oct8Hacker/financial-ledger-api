package io.github.oct8hacker.ledger.chain;

import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/** Ephemeral keys for Spring contexts in this test JVM. Never packaged in the application jar. */
public class TestLedgerKey implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    private static final String KEY = generate();
    private static final String ADMIN_KEY = generate();

    private static String generate() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        TestPropertyValues.of("LEDGER_HMAC_KEY=" + KEY, "LEDGER_ADMIN_KEY=" + ADMIN_KEY).applyTo(context);
    }
}
