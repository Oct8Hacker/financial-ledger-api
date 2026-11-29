package io.github.oct8hacker.ledger.posting;

import java.util.Objects;
import java.util.UUID;

/**
 * A validated deposit or transfer, ready to post (FR-1.7, FR-2.1). W7 builds it from the HTTP request
 * after validation; amounts are positive integers in minor units (TQ-6, IF-2).
 */
public sealed interface PostingCommand {

    long amount();

    String referenceId();

    /** Funding account for the wallet's currency, then the wallet (FR-1.7). */
    record Deposit(UUID walletId, long amount, String referenceId) implements PostingCommand {
        public Deposit {
            Objects.requireNonNull(walletId);
            requireValid(amount, referenceId);
        }
    }

    /** Source wallet to destination wallet, same currency (FR-2.1). */
    record Transfer(UUID sourceWalletId, UUID destinationWalletId, long amount, String referenceId)
            implements PostingCommand {
        public Transfer {
            Objects.requireNonNull(sourceWalletId);
            Objects.requireNonNull(destinationWalletId);
            requireValid(amount, referenceId);
        }
    }

    private static void requireValid(long amount, String referenceId) {
        if (amount <= 0) {
            throw new IllegalArgumentException("Amount must be positive");
        }
        Objects.requireNonNull(referenceId);
    }
}
