package io.github.oct8hacker.ledger.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;
import java.util.regex.Pattern;

public final class IdempotencyKey {
    private static final Pattern UUID_TEXT = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}",
            Pattern.CASE_INSENSITIVE);

    private final byte[] hash;

    private IdempotencyKey(UUID key) {
        hash = sha256(key.toString());
    }

    public static IdempotencyKey parse(String header) {
        if (header == null) {
            throw new IllegalArgumentException("Missing Idempotency-Key");
        }
        String value = header;
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1);
        }
        if (!UUID_TEXT.matcher(value).matches()) {
            throw new IllegalArgumentException("Malformed Idempotency-Key");
        }
        return new IdempotencyKey(UUID.fromString(value));
    }

    public byte[] hash() {
        return hash.clone();
    }

    static byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
