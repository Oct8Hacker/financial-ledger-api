package io.github.oct8hacker.ledger.wallet;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

/**
 * The opaque {@code cursor} of IF-8: the chain sequence of the last entry already returned, encoded so clients
 * treat it as a token. The next page holds the entries strictly before it, so new postings never shift a page.
 */
final class EntryCursor {

    private static final String PREFIX = "v1:";
    private static final Pattern SEQUENCE = Pattern.compile("[1-9][0-9]{0,18}");

    private EntryCursor() {
    }

    static String encode(long sequence) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString((PREFIX + sequence).getBytes(StandardCharsets.US_ASCII));
    }

    /** {@link Long#MAX_VALUE} for the first page; otherwise the sequence to read before. */
    static long decode(String cursor) {
        if (cursor == null) {
            return Long.MAX_VALUE;
        }
        try {
            String text = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII);
            if (text.startsWith(PREFIX) && SEQUENCE.matcher(text.substring(PREFIX.length())).matches()) {
                return Long.parseLong(text.substring(PREFIX.length()));
            }
        } catch (IllegalArgumentException ignored) {
            // Not base64, or out of range: same answer as any other invalid cursor.
        }
        String detail = "The cursor must be a next_cursor value from a previous page.";
        throw ApiProblems.problem(HttpStatus.BAD_REQUEST, "invalid-cursor", "Invalid cursor", detail,
                List.of(ApiProblems.field("/query/cursor", detail)));
    }
}
