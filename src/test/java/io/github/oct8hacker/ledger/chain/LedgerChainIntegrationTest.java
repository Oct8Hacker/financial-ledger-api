package io.github.oct8hacker.ledger.chain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Tag("FR-3.5")
class LedgerChainIntegrationTest {
    @Autowired
    private LedgerChain chain;
    @Autowired
    private LedgerKeyProvider key;
    @Autowired
    private JdbcTemplate db;
    @Autowired
    private DataSource source;
    @Autowired
    private PlatformTransactionManager manager;

    private static final Instant FIXED = Instant.parse("2026-01-01T00:00:00.123456789Z");
    private static final Instant PERSISTED = Instant.parse("2026-01-01T00:00:00.123456Z");

    @TestBean(enforceOverride = true)
    private Clock clock;

    static Clock clock() {
        return Clock.fixed(FIXED, ZoneOffset.UTC);
    }

    @Test
    void verifiesPersistedPairAndRollsBackWithCaller() {
        assertThrows(IllegalTransactionStateException.class, chain::lockHead);
        UUID tx = UUID.randomUUID();
        var before = currentAnchor();
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            var entries = entries(tx);
            chain.lockHead();
            insertTransaction(tx);
            var pair = chain.append(entries);
            chain.advanceHead(pair.getLast());
            for (var entry : pair) {
                assertEquals(PERSISTED, entry.createdAt());
                assertEquals(PERSISTED, db.queryForObject("SELECT created_at FROM ledger_entries WHERE id=?",
                        (row, n) -> row.getTimestamp(1).toInstant(), entry.id()));
            }
            Connection connection = DataSourceUtils.getConnection(source);
            try {
                var tip = CheckpointWriter.verify(connection, key, before, clock);
                assertEquals(before.sequence() + 2, tip.sequence());
                assertEquals(pair.getLast().id(), tip.entryId());
                assertEquals(tip, CheckpointWriter.verify(connection, key, tip, clock));
                var stale = new CheckpointStore.Anchor(tip.sequence(), UUID.randomUUID(), tip.hash(), Instant.EPOCH);
                assertThrows(IllegalStateException.class, () -> CheckpointWriter.verify(connection, key, stale, clock));
                var otherKey = new LedgerKeyProvider("AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=");
                assertThrows(IllegalStateException.class, () -> CheckpointWriter.verify(connection, otherKey, tip,
                        clock));
            } catch (Exception e) {
                throw new AssertionError(e);
            } finally {
                DataSourceUtils.releaseConnection(connection, source);
            }
            status.setRollbackOnly();
        });
        assertRolledBack(tx, before);

        // A finished transaction cannot leave a head lock marker for the next caller.
        assertThrows(IllegalStateException.class, () ->
                new TransactionTemplate(manager).executeWithoutResult(status -> chain.append(entries(tx))));
    }

    @Tag("TQ-2")
    @Test
    void aChainFailureMarksTheWholePostingRollbackOnly() {
        UUID tx = UUID.randomUUID();
        var before = currentAnchor();
        assertThrows(UnexpectedRollbackException.class, () ->
                new TransactionTemplate(manager).executeWithoutResult(status -> {
                    var entries = entries(tx);
                    chain.lockHead();
                    insertTransaction(tx);
                    var pair = chain.append(entries);
                    db.update("UPDATE accounts SET stored_balance=125 WHERE id=?", entries.getLast().accountId());
                    // Even if W3 catches the exception, Spring refuses to commit the failed posting.
                    assertThrows(IllegalStateException.class, () -> chain.advanceHead(pair.getFirst()));
                }));
        assertRolledBack(tx, before);
    }

    @Test
    void headLockBlocksAnotherPostingTransaction() throws Exception {
        var transaction = new TransactionTemplate(manager);
        var waitingPid = new CompletableFuture<Integer>();
        var acquired = new CompletableFuture<Void>();
        try (var executor = Executors.newSingleThreadExecutor()) {
            transaction.executeWithoutResult(status -> {
                int holderPid = db.queryForObject("SELECT pg_backend_pid()", Integer.class);
                chain.lockHead();
                executor.submit(() -> {
                    try {
                        transaction.executeWithoutResult(waiter -> {
                            db.execute("SET LOCAL lock_timeout='10s'");
                            waitingPid.complete(db.queryForObject("SELECT pg_backend_pid()", Integer.class));
                            chain.lockHead();
                            waiter.setRollbackOnly();
                        });
                        acquired.complete(null);
                    } catch (RuntimeException failure) {
                        waitingPid.completeExceptionally(failure);
                        acquired.completeExceptionally(failure);
                    }
                });
                try {
                    int pid = waitingPid.get(5, TimeUnit.SECONDS);
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                    boolean blocked = false;
                    while (!blocked && !acquired.isDone() && System.nanoTime() < deadline) {
                        blocked = Boolean.TRUE.equals(db.queryForObject(
                                "SELECT ? = ANY(pg_blocking_pids(?))", Boolean.class, holderPid, pid));
                        if (!blocked) {
                            Thread.sleep(20);
                        }
                    }
                    assertTrue(blocked, "PostgreSQL must report the first transaction blocking the second");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                status.setRollbackOnly();
            });
            acquired.get(5, TimeUnit.SECONDS);
        }
    }

    private List<LedgerChain.NewEntry> entries(UUID tx) {
        UUID user = UUID.randomUUID();
        UUID wallet = UUID.randomUUID();
        db.update("INSERT INTO users VALUES (?,now())", user);
        db.update("INSERT INTO accounts(id,account_type,currency) VALUES (?,'wallet','INR')", wallet);
        db.update("INSERT INTO wallets(account_id,currency,user_id) VALUES (?,'INR',?)", wallet, user);
        UUID funding = db.queryForObject("SELECT account_id FROM funding_accounts WHERE currency='INR'", UUID.class);
        db.queryForList("SELECT id FROM accounts WHERE id IN (?,?) ORDER BY id FOR UPDATE", funding, wallet);
        return List.of(new LedgerChain.NewEntry(UUID.randomUUID(), tx, funding, "D", 125),
                new LedgerChain.NewEntry(UUID.randomUUID(), tx, wallet, "C", 125));
    }

    private void insertTransaction(UUID tx) {
        db.update("""
                INSERT INTO transactions(id,type,currency,reference_id,request_fingerprint,created_at)
                VALUES (?,'deposit','INR',?,?,?)
                """, tx, tx.toString(), new byte[32], Timestamp.from(PERSISTED));
    }

    private CheckpointStore.Anchor currentAnchor() {
        return db.queryForObject("""
                SELECT last_seq, e.id, encode(last_hash,'hex')
                FROM chain_head LEFT JOIN ledger_entries e ON chain_seq=last_seq WHERE chain_head.id=1
                """, (row, n) -> new CheckpointStore.Anchor(row.getLong(1), row.getObject(2, UUID.class),
                        row.getString(3), Instant.EPOCH));
    }

    private void assertRolledBack(UUID tx, CheckpointStore.Anchor before) {
        assertEquals(0, db.queryForObject("SELECT count(*) FROM ledger_entries WHERE transaction_id=?",
                Integer.class, tx));
        assertEquals(0, db.queryForObject("SELECT count(*) FROM transactions WHERE id=?", Integer.class, tx));
        assertEquals(before, currentAnchor());
    }
}
