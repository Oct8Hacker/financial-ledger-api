package io.github.oct8hacker.ledger.posting;

import io.github.oct8hacker.ledger.idempotency.ClaimResult;
import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import java.util.Objects;

/** What a keyed deposit or transfer produced, for W7 to write (ADR-003 §4). */
public sealed interface PostingResult {

    /** The posting transaction committed; write these bytes unchanged (201, 200 replay or a stored 4xx). */
    record Responded(StoredResponse response) implements PostingResult {
        public Responded {
            Objects.requireNonNull(response);
        }
    }

    /**
     * The key was not claimed: a stored response to replay, 409, 422 for a changed payload, or 503. W7 maps
     * these with its claim problem details.
     */
    record NotClaimed(ClaimResult result) implements PostingResult {
        public NotClaimed {
            Objects.requireNonNull(result);
            if (result instanceof ClaimResult.Claimed) {
                throw new IllegalArgumentException("A claimed key is posted, not returned");
            }
        }
    }
}
