package io.github.oct8hacker.ledger.chain;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcLedgerChain implements LedgerChain {
    private record Head(long sequence, byte[] hash) {}
    private record Account(String type, String currency) {}

    private final Object lockedHeadResource = new Object();
    private final JdbcTemplate db;
    private final Clock clock;
    private final LedgerKeyProvider key;

    public JdbcLedgerChain(JdbcTemplate db, Clock clock, LedgerKeyProvider key) {
        this.db = db;
        this.clock = clock;
        this.key = key;
    }

    public void lockHead() {
        if (!TransactionSynchronizationManager.hasResource(lockedHeadResource)) {
            Head head = db.queryForObject("SELECT last_seq,last_hash FROM chain_head WHERE id=1 FOR UPDATE",
                    (row, n) -> new Head(row.getLong(1), row.getBytes(2)));
            TransactionSynchronizationManager.bindSynchronizedResource(lockedHeadResource, head);
        }
    }

    private Head requireLockedHead() {
        if (TransactionSynchronizationManager.getResource(lockedHeadResource) instanceof Head head) {
            return head;
        }
        throw new IllegalStateException("Call lockHead before appending or advancing in this posting transaction");
    }

    public List<ChainedEntry> append(List<NewEntry> entries) {
        if (entries.size() != 2 || !"D".equals(entries.get(0).direction()) || !"C".equals(entries.get(1).direction())
                || !entries.get(0).transactionId().equals(entries.get(1).transactionId())
                || entries.get(0).amount() != entries.get(1).amount()) {
            throw new IllegalArgumentException("Expected a debit and credit for the same transaction and amount");
        }
        Head head = requireLockedHead();
        List<ChainedEntry> result = new ArrayList<>(2);
        String currency = db.queryForObject("SELECT currency FROM transactions WHERE id=?", String.class,
                entries.get(0).transactionId());
        for (NewEntry entry : entries) {
            Account account = db.queryForObject("""
                    SELECT a.account_type,a.currency FROM accounts a
                    WHERE a.id=? AND (EXISTS (SELECT 1 FROM wallets w WHERE w.account_id=a.id)
                        OR EXISTS (SELECT 1 FROM funding_accounts f WHERE f.account_id=a.id))
                    """, (r, n) -> new Account(r.getString(1), r.getString(2)), entry.accountId());
            if (!account.currency().equals(currency)) {
                throw new IllegalArgumentException("Entry and transaction currencies differ");
            }
            long seq = Math.incrementExact(head.sequence());
            Instant time = clock.instant().truncatedTo(ChronoUnit.MICROS);
            byte[] hash = key.hash(head.hash(), seq, entry.id(), entry.transactionId(), account.type(),
                    entry.accountId(), entry.direction(), entry.amount(), currency, time);
            db.update("""
                    INSERT INTO ledger_entries (id, transaction_id, account_id, direction, amount, chain_seq,
                        prev_hash, entry_hash, format_version, key_id, created_at) VALUES (?,?,?,?,?,?,?,?,1,1,?)
                    """, entry.id(), entry.transactionId(), entry.accountId(), entry.direction(), entry.amount(),
                    seq, head.hash(), hash, Timestamp.from(time));
            result.add(new ChainedEntry(entry.id(), seq, HexFormat.of().formatHex(hash), time));
            head = new Head(seq, hash);
        }
        return List.copyOf(result);
    }

    public void advanceHead(ChainedEntry last) {
        requireLockedHead();
        int updated = db.update("""
                UPDATE chain_head h SET last_seq=c.chain_seq,last_hash=c.entry_hash FROM ledger_entries c
                JOIN ledger_entries d ON d.transaction_id=c.transaction_id AND d.direction='D'
                WHERE h.id=1 AND c.id=? AND c.chain_seq=? AND c.entry_hash=? AND c.direction='C'
                    AND d.chain_seq=h.last_seq+1 AND c.chain_seq=d.chain_seq+1
                    AND d.prev_hash=h.last_hash AND c.prev_hash=d.entry_hash
                """, last.id(), last.sequence(), HexFormat.of().parseHex(last.hashHex()));
        if (updated != 1) {
            throw new IllegalStateException("Ledger head does not match the appended pair");
        }
    }
}
