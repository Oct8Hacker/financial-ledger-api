package io.github.oct8hacker.ledger.reconciliation;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigInteger;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ReconciliationResponse(
        String status,
        List<Check> checks,
        @JsonProperty("currency_totals") List<CurrencyTotal> currencyTotals,
        @JsonProperty("wallets_checked") long walletsChecked,
        @JsonProperty("snapshot_time") Instant snapshotTime,
        @JsonProperty("latest_checkpoint_time") Instant latestCheckpointTime) {

    public record Check(String name, String result, @JsonProperty("failure_count") long failureCount,
            List<?> failures) {
        static Check of(String name, long count, List<?> failures) {
            return new Check(name, count == 0 ? "pass" : "fail", count, List.copyOf(failures));
        }
    }

    public record CurrencyTotal(String currency,
            @JsonProperty("total_debits") BigInteger totalDebits,
            @JsonProperty("total_credits") BigInteger totalCredits, boolean balanced) {}

    public record WalletFailure(@JsonProperty("wallet_id") UUID walletId, String currency,
            @JsonProperty("stored_balance") BigInteger storedBalance,
            @JsonProperty("ledger_balance") BigInteger ledgerBalance, BigInteger difference) {}

    public record TransactionFailure(@JsonProperty("transaction_id") UUID transactionId) {}
}
