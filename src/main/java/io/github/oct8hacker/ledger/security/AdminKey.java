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

    public AdminKey(@Value("${LEDGER_ADMIN_KEY:}") String configured,
            @Value("${LEDGER_HMAC_KEY:}") String ledgerKey) {
        byte[] admin = decodeKey(configured, "LEDGER_ADMIN_KEY");
        try {
            byte[] hmac = decodeKey(ledgerKey, "LEDGER_HMAC_KEY");
            try {
                if (MessageDigest.isEqual(admin, hmac)) {
                    throw new IllegalArgumentException(
                            "LEDGER_ADMIN_KEY and LEDGER_HMAC_KEY must use different key material");
                }
            } finally {
                Arrays.fill(hmac, (byte) 0);
            }
            expectedDigest = digest(configured);
        } finally {
            Arrays.fill(admin, (byte) 0);
        }
    }

    private static byte[] decodeKey(String encoded, String name) {
        String error = name + " requires canonical Base64 and at least 32 bytes";
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException ignored) {
            throw new IllegalArgumentException(error);
        }
        if (decoded.length < 32 || !Base64.getEncoder().encodeToString(decoded).equals(encoded)) {
            Arrays.fill(decoded, (byte) 0);
            throw new IllegalArgumentException(error);
        }
        return decoded;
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
}
