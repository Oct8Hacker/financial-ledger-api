package io.github.oct8hacker.ledger.idempotency;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.regex.Pattern;

public final class RequestFingerprint {
    private static final Pattern UUID_PATH_SEGMENT = Pattern.compile(
            "(?<=/)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(?=/|$)",
            Pattern.CASE_INSENSITIVE);

    private final byte[] hash;

    private RequestFingerprint(byte[] hash) {
        this.hash = hash;
    }

    /**
     * Accepts a validated HTTP method, resolved path, and validated body fields.
     * Pass UUID fields as UUID values, integer amounts as integral numbers, and text as strings.
     */
    public static RequestFingerprint fromValidatedRequest(
            String method, String path, Map<String, ?> bodyFields) {
        String canonicalPath = UUID_PATH_SEGMENT.matcher(path)
                .replaceAll(match -> match.group().toLowerCase(Locale.ROOT));
        StringJoiner canonical = new StringJoiner("\n").add(method).add(canonicalPath);
        new TreeMap<>(bodyFields).forEach((name, value) -> {
            String text = value.toString();
            if ("currency".equals(name)) {
                text = text.toUpperCase(Locale.ROOT);
            }
            canonical.add(name + "=" + text);
        });
        return new RequestFingerprint(IdempotencyKey.sha256(canonical.toString()));
    }

    public byte[] hash() {
        return hash.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof RequestFingerprint fingerprint && Arrays.equals(hash, fingerprint.hash);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(hash);
    }
}
