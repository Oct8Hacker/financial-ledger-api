package io.github.oct8hacker.ledger.posting;

import java.util.Objects;
import java.util.UUID;

/** An admin request to reverse one transfer (FR-4.3 to FR-4.7). No Idempotency-Key is involved. */
public record ReversalCommand(UUID transferId) {
    public ReversalCommand {
        Objects.requireNonNull(transferId);
    }
}
