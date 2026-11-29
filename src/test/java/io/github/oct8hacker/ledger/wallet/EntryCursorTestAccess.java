package io.github.oct8hacker.ledger.wallet;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Builds cursor tokens with arbitrary contents, to test that only valid ones are accepted. */
final class EntryCursorTestAccess {

    private EntryCursorTestAccess() {
    }

    static String raw(String text) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.US_ASCII));
    }
}
