package io.github.oct8hacker.ledger.reconciliation;

import io.github.oct8hacker.ledger.chain.CheckpointStore.Anchor;
import io.github.oct8hacker.ledger.chain.LedgerChainAudit;
import io.github.oct8hacker.ledger.reconciliation.ReconciliationResponse.Check;
import io.github.oct8hacker.ledger.reconciliation.ReconciliationResponse.CurrencyTotal;
import io.github.oct8hacker.ledger.reconciliation.ReconciliationResponse.TransactionFailure;
import io.github.oct8hacker.ledger.reconciliation.ReconciliationResponse.WalletFailure;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReconciliationService {
    private static final int DETAIL_LIMIT = 100;

    private final JdbcTemplate db;
    private final LedgerChainAudit chainAudit;

    public ReconciliationService(JdbcTemplate db, LedgerChainAudit chainAudit) {
        this.db = db;
        this.chainAudit = chainAudit;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ReconciliationResponse scan(List<Anchor> anchors) {
        Instant snapshotTime = db.queryForObject("SELECT statement_timestamp()",
                (row, n) -> row.getTimestamp(1).toInstant());
        List<CurrencyTotal> totals = currencyTotals();
        long walletsChecked = db.queryForObject("SELECT count(*) FROM wallets", Long.class);
        var currencyFailures = totals.stream().filter(total -> !total.balanced()).toList();
        var chainFailure = chainAudit.firstFailure(anchors);
        List<Check> checks = List.of(Check.of("currency_totals", currencyFailures.size(), currencyFailures),
                wallets(), transactions(),
                Check.of("hash_chain", chainFailure.size(), chainFailure));
        String status = checks.stream().allMatch(check -> check.failureCount() == 0) ? "ok" : "mismatch";
        return new ReconciliationResponse(status, checks, totals, walletsChecked, snapshotTime,
                anchors.getLast().recordedAt());
    }

    private List<CurrencyTotal> currencyTotals() {
        return db.query("""
                WITH totals AS (
                    SELECT a.currency,
                        SUM(e.amount) FILTER (WHERE e.direction = 'D') AS debits,
                        SUM(e.amount) FILTER (WHERE e.direction = 'C') AS credits
                    FROM ledger_entries e JOIN accounts a ON a.id = e.account_id
                    GROUP BY a.currency
                )
                SELECT supported.currency, COALESCE(totals.debits, 0), COALESCE(totals.credits, 0)
                FROM (VALUES ('INR'), ('USD')) AS supported(currency)
                LEFT JOIN totals USING (currency) ORDER BY supported.currency
                """, (row, n) -> {
            var debit = row.getBigDecimal(2).toBigIntegerExact();
            var credit = row.getBigDecimal(3).toBigIntegerExact();
            return new CurrencyTotal(row.getString(1), debit, credit, debit.equals(credit));
        });
    }

    private Check wallets() {
        return db.query("""
                WITH balances AS (
                    SELECT w.account_id, a.currency, a.stored_balance,
                        COALESCE(SUM(CASE e.direction WHEN 'C' THEN e.amount ELSE -e.amount END), 0)
                            AS ledger_balance
                    FROM wallets w JOIN accounts a ON a.id = w.account_id
                    LEFT JOIN ledger_entries e ON e.account_id = w.account_id
                    GROUP BY w.account_id, a.currency, a.stored_balance
                )
                SELECT *, COUNT(*) OVER () FROM balances WHERE stored_balance <> ledger_balance
                ORDER BY account_id LIMIT ?
                """, rows -> {
            long count = 0;
            var details = new ArrayList<WalletFailure>();
            while (rows.next()) {
                count = rows.getLong(5);
                var stored = rows.getBigDecimal(3).toBigIntegerExact();
                var ledger = rows.getBigDecimal(4).toBigIntegerExact();
                details.add(new WalletFailure(rows.getObject(1, UUID.class), rows.getString(2),
                        stored, ledger, stored.subtract(ledger)));
            }
            return Check.of("wallet_balances", count, details);
        }, DETAIL_LIMIT);
    }

    private Check transactions() {
        return db.query("""
                WITH invalid AS (
                    SELECT t.id
                    FROM transactions t LEFT JOIN ledger_entries e ON e.transaction_id = t.id
                    LEFT JOIN accounts a ON a.id = e.account_id
                    GROUP BY t.id, t.currency
                    HAVING COUNT(*) FILTER (WHERE e.direction = 'D') <> 1
                        OR COUNT(*) FILTER (WHERE e.direction = 'C') <> 1
                        OR SUM(e.amount) FILTER (WHERE e.direction = 'D')
                            IS DISTINCT FROM SUM(e.amount) FILTER (WHERE e.direction = 'C')
                        OR BOOL_OR(a.currency IS DISTINCT FROM t.currency)
                )
                SELECT id, COUNT(*) OVER () FROM invalid ORDER BY id LIMIT ?
                """, rows -> {
            long count = 0;
            var details = new ArrayList<TransactionFailure>();
            while (rows.next()) {
                count = rows.getLong(2);
                details.add(new TransactionFailure(rows.getObject(1, UUID.class)));
            }
            return Check.of("transaction_balance", count, details);
        }, DETAIL_LIMIT);
    }
}
