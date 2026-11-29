package io.github.oct8hacker.ledger.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

@Tag("NFR-8")
class AdminKeyConfigurationTest {
    @Test
    void startupRejectsSharedKeyMaterial() {
        String key = randomKey();
        try (var context = context(key, key)) {
            assertThatThrownBy(context::refresh).isInstanceOf(BeanCreationException.class)
                    .hasRootCauseMessage("LEDGER_ADMIN_KEY and LEDGER_HMAC_KEY must use different key material");
        }
    }

    @Test
    void startupAcceptsDistinctKeys() {
        String admin = randomKey();
        try (var context = context(admin, randomKey())) {
            context.refresh();
            assertTrue(context.getBean(AdminKey.class).accepts(List.of(admin)));
        }
    }

    private static AnnotationConfigApplicationContext context(String admin, String hmac) {
        var context = new AnnotationConfigApplicationContext();
        TestPropertyValues.of("LEDGER_ADMIN_KEY=" + admin, "LEDGER_HMAC_KEY=" + hmac).applyTo(context);
        context.register(AdminKey.class);
        return context;
    }

    private static String randomKey() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }
}
