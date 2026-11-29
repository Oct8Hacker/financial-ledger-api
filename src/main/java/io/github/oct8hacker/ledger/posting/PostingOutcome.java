package io.github.oct8hacker.ledger.posting;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * What one posting attempt decided, built inside the posting transaction and handed to W7's
 * {@link ResponseRenderer} there (posting-service interface §2 step 8, §6 decision 1).
 */
public sealed interface PostingOutcome {

    /** A new deposit, transfer or reversal was written in this transaction (201). */
    record Posted(TransactionView transaction) implements PostingOutcome {
        public Posted {
            Objects.requireNonNull(transaction);
        }
    }

    /** A new key matched an existing reference_id and fingerprint: the original, nothing new (200, FR-2.12). */
    record ReferenceReplay(TransactionView original) implements PostingOutcome {
        public ReferenceReplay {
            Objects.requireNonNull(original);
        }
    }

    /** A business rule failed; nothing was posted (FR-2.10, FR-4.6). */
    record BusinessRejection(Rejection reason) implements PostingOutcome {
        public BusinessRejection {
            Objects.requireNonNull(reason);
        }
    }

    /**
     * One committed transaction with its two entries, as the W7 response contract needs it. For a deposit,
     * {@code creditAccountId} is the wallet; for a transfer, {@code debitAccountId} is the source and
     * {@code creditAccountId} the destination; for a reversal, {@code originalTransferId} is set.
     */
    record TransactionView(UUID id, String type, String referenceId, Instant createdAt, String currency,
                           long amount, UUID debitAccountId, UUID creditAccountId, UUID originalTransferId) {
    }

    /** Business rejections, with the status the SRS gives each one. */
    enum Rejection {
        WALLET_NOT_FOUND(404),
        FUNDING_ACCOUNT_NOT_FOUND(404),
        TRANSFER_NOT_FOUND(404),
        INSUFFICIENT_FUNDS(422),
        CURRENCY_MISMATCH(422),
        SAME_WALLET(422),
        REFERENCE_ID_REUSED(422),
        NOT_REVERSIBLE(422),
        ALREADY_REVERSED(422);

        private final int status;

        Rejection(int status) {
            this.status = status;
        }

        public int status() {
            return status;
        }
    }
}
