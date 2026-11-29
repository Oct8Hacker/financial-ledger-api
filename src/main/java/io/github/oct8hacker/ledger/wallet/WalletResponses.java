package io.github.oct8hacker.ledger.wallet;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.List;
import java.util.UUID;

/**
 * JSON bodies of the W2 endpoints. Field names are snake_case like the W7 contract (#52); amounts and
 * balances are integers in minor units with their currency (IF-13); timestamps are UTC with exactly six
 * fractional digits and a final {@code Z}, the same format W7 uses.
 */
final class WalletResponses {

    private static final DateTimeFormatter UTC_MICROS = new DateTimeFormatterBuilder().appendInstant(6).toFormatter();

    private WalletResponses() {
    }

    static String timestamp(Instant instant) {
        return UTC_MICROS.format(instant);
    }

    record User(UUID id, @JsonProperty("created_at") String createdAt) {
    }

    record Wallet(UUID id, @JsonProperty("user_id") UUID userId, String currency, long balance,
                  @JsonProperty("created_at") String createdAt) {

        static Wallet of(WalletRepository.WalletRow row) {
            return new Wallet(row.id(), row.userId(), row.currency(), row.balance(), timestamp(row.createdAt()));
        }
    }

    /** One ledger entry on this wallet; {@code direction} is {@code credit} (money in) or {@code debit}. */
    record Entry(@JsonProperty("entry_id") UUID entryId, @JsonProperty("transaction_id") UUID transactionId,
                 @JsonProperty("transaction_type") String transactionType, String direction, long amount,
                 String currency, @JsonProperty("created_at") String createdAt) {

        static Entry of(WalletRepository.EntryRow row) {
            return new Entry(row.entryId(), row.transactionId(), row.type(),
                    "C".equals(row.direction()) ? "credit" : "debit", row.amount(), row.currency(),
                    timestamp(row.createdAt()));
        }
    }

    /** IF-8: one page, newest first; {@code next_cursor} is null on the last page. */
    record EntryPage(List<Entry> items, @JsonProperty("next_cursor") String nextCursor) {
    }
}
