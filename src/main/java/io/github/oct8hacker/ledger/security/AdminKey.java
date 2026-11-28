package io.github.oct8hacker.ledger.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AdminKey {
    public static final String HEADER = "X-Admin-Key";

    private final byte[] expectedDigest;

    public AdminKey(@Value("${LEDGER_ADMIN_KEY:}") String configured) {
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(configured);
        } catch (IllegalArgumentException ignored) {
            throw invalidKey();
        }
        try {
            if (decoded.length < 32 || !Base64.getEncoder().encodeToString(decoded).equals(configured)) {
                throw invalidKey();
            }
            expectedDigest = digest(configured);
        } finally {
            Arrays.fill(decoded, (byte) 0);
        }
    }

    /** Compare equal-length digests so comparison time does not depend on a matching prefix. */
    public boolean accepts(List<String> submitted) {
        return submitted != null && submitted.size() == 1
                && MessageDigest.isEqual(expectedDigest, digest(submitted.getFirst()));
    }

    private static byte[] digest(String key) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static IllegalArgumentException invalidKey() {
        return new IllegalArgumentException("LEDGER_ADMIN_KEY requires canonical Base64 and at least 32 bytes");
    }
}
