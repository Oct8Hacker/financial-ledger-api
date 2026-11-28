package io.github.oct8hacker.ledger.chain;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class LedgerKeyProvider {
    private static final DateTimeFormatter UTC_MICROS = new DateTimeFormatterBuilder().appendInstant(6).toFormatter();
    private final SecretKeySpec key;

    public LedgerKeyProvider(String encoded) {
        if (encoded == null || encoded.isEmpty()) {
            throw new IllegalArgumentException("LEDGER_HMAC_KEY is required");
        }
        byte[] raw = Base64.getDecoder().decode(encoded);
        if (raw.length < 32 || !Base64.getEncoder().encodeToString(raw).equals(encoded)) {
            throw new IllegalArgumentException("LEDGER_HMAC_KEY requires canonical base64 and at least 32 bytes");
        }
        key = new SecretKeySpec(raw, "HmacSHA256");
        java.util.Arrays.fill(raw, (byte) 0);
    }

    byte[] hash(byte[] previous, long seq, UUID id, UUID transaction, String type, UUID account,
            String direction, long amount, String currency, Instant time) {
        if (previous.length != 32 || seq <= 0 || amount <= 0 || time.getNano() % 1000 != 0
                || !("wallet".equals(type) || "funding".equals(type))
                || !("D".equals(direction) || "C".equals(direction))
                || !("INR".equals(currency) || "USD".equals(currency))) {
            throw new IllegalArgumentException("Invalid canonical ledger entry");
        }
        String entry = String.join("|", "v1", "1", Long.toString(seq), id.toString(), transaction.toString(),
                type, account.toString(), direction, Long.toString(amount), currency, UTC_MICROS.format(time));
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            mac.update(previous);
            return mac.doFinal(entry.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }
}
