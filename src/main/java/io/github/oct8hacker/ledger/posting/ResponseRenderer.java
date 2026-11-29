package io.github.oct8hacker.ledger.posting;

import io.github.oct8hacker.ledger.idempotency.StoredResponse;

/**
 * Turns a posting outcome into the exact response bytes, inside the posting transaction and before W4's
 * guarded completion, so the first response and every replay are byte-identical (posting-service interface
 * §3 and §6 decision 1). W7 implements it; it does no database reads.
 */
public interface ResponseRenderer {

    StoredResponse render(PostingOutcome outcome);
}
