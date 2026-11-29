package io.github.oct8hacker.ledger.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("TQ-1")
class RequestFingerprintTest {
    private static final UUID WALLET = UUID.fromString("abcdef01-2345-6789-abcd-ef0123456789");
    private static final String PATH = "/v1/wallets/" + WALLET + "/deposits";

    @Test
    void hashesCanonicalRequestInFieldNameOrder() {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("wallet_id", WALLET);
        fields.put("reference_id", "Ref_1");
        fields.put("currency", "inr");
        fields.put("amount", 125L);

        var fingerprint = RequestFingerprint.fromValidatedRequest(
                "POST", "/v1/wallets/ABCDEF01-2345-6789-ABCD-EF0123456789/deposits", fields);

        assertThat(HexFormat.of().formatHex(fingerprint.hash()))
                .isEqualTo("944b485a72632ff7b59c82cd993bce0d5c5e8d86108310583523ff9bd9196808");
        assertThat(fingerprint).isEqualTo(RequestFingerprint.fromValidatedRequest(
                "POST", PATH, Map.of("amount", 125, "currency", "INR", "reference_id", "Ref_1", "wallet_id", WALLET)));
    }

    @Test
    void changesWhenMethodPathAmountOrReferenceChanges() {
        var fields = Map.of("amount", 125L, "reference_id", "Ref_1");
        var fingerprint = RequestFingerprint.fromValidatedRequest("POST", PATH, fields);

        assertThat(fingerprint).isNotEqualTo(RequestFingerprint.fromValidatedRequest("PUT", PATH, fields));
        assertThat(fingerprint).isNotEqualTo(RequestFingerprint.fromValidatedRequest(
                "POST", PATH.replace(WALLET.toString(), "12345678-2345-6789-abcd-ef0123456789"), fields));
        assertThat(fingerprint).isNotEqualTo(RequestFingerprint.fromValidatedRequest(
                "POST", PATH, Map.of("amount", 126L, "reference_id", "Ref_1")));
        assertThat(fingerprint).isNotEqualTo(RequestFingerprint.fromValidatedRequest(
                "POST", PATH, Map.of("amount", 125L, "reference_id", "ref_1")));
    }

    @Test
    void keyHashIsSeparateFromTheRequestFingerprint() {
        var fingerprint = RequestFingerprint.fromValidatedRequest("POST", PATH, Map.of());
        assertThat(fingerprint.hash()).isNotEqualTo(IdempotencyKey.parse(WALLET.toString()).hash());
    }
}
