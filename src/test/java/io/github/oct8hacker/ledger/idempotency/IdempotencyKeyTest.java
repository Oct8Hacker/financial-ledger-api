package io.github.oct8hacker.ledger.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.HexFormat;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class IdempotencyKeyTest {
    @Tag("TQ-1")
    @ParameterizedTest
    @ValueSource(strings = {
        "abcdef01-2345-6789-abcd-ef0123456789",
        "ABCDEF01-2345-6789-ABCD-EF0123456789",
        "\"ABCDEF01-2345-6789-ABCD-EF0123456789\""
    })
    void hashesCanonicalUuidRegardlessOfCaseAndQuotes(String header) {
        assertThat(HexFormat.of().formatHex(IdempotencyKey.parse(header).hash()))
                .isEqualTo("5927dbb3765a5914ecb95d06939655d9561d0fc47041902a9600b818d81cc6fa");
    }

    @Tag("IF-7")
    @Tag("TQ-4")
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"not-a-uuid", "1-2-3-4-5", "\"", "\"abcdef01-2345-6789-abcd-ef0123456789"})
    void rejectsMissingOrMalformedHeader(String header) {
        assertThatIllegalArgumentException().isThrownBy(() -> IdempotencyKey.parse(header));
    }
}
