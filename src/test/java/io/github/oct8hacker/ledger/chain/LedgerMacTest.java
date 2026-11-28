package io.github.oct8hacker.ledger.chain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("FR-4.8")
class LedgerMacTest {
    @Test
    void matchesIndependentVectorWithSixFractionalDigits() {
        var mac = new LedgerKeyProvider("AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=");
        var zero = "00000000-0000-4000-8000-00000000000";
        var hash = mac.hash(new byte[32], 1, UUID.fromString(zero + "1"), UUID.fromString(zero + "2"),
                "wallet", UUID.fromString(zero + "3"), "D", 123, "INR", Instant.parse("2026-01-01T00:00:00.12Z"));
        assertEquals("165fc9d0b222d60623d6db30230e696a0bcf0c15760c2610386d5ae8d5c41c96",
                HexFormat.of().formatHex(hash));
    }

    @Test
    void rejectsMissingShortAndMalformedKeys() {
        for (var value : new String[]{null, "", "YWJj", "malformed!"}) {
            assertThrows(IllegalArgumentException.class, () -> new LedgerKeyProvider(value));
        }
    }
}
