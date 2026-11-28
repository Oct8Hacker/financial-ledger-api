package io.github.oct8hacker.ledger.chain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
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

    @Test
    void verifiesPersistedPairAndRollsBackWithCaller() {
        assertThrows(IllegalTransactionStateException.class, chain::lockHead);
        UUID tx = UUID.randomUUID();
        var genesis = new CheckpointStore.Anchor(0, null, "0".repeat(64), Instant.EPOCH);
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            UUID funding = db.queryForObject("SELECT account_id FROM funding_accounts WHERE currency='INR'",
                    UUID.class);
            UUID user = UUID.randomUUID();
            UUID wallet = UUID.randomUUID();
            db.update("INSERT INTO users VALUES (?,now())", user);
            db.update("INSERT INTO accounts(id,account_type,currency) VALUES (?,'wallet','INR')", wallet);
            db.update("INSERT INTO wallets(account_id,currency,user_id) VALUES (?,'INR',?)", wallet, user);
            chain.lockHead();
            db.update("""
                    INSERT INTO transactions(id,type,currency,reference_id,request_fingerprint,created_at)
                    VALUES (?,'deposit','INR',?,?,now())
                    """, tx, tx.toString(), new byte[32]);
            var pair = chain.append(List.of(new LedgerChain.NewEntry(UUID.randomUUID(), tx, funding, "D", 125),
                    new LedgerChain.NewEntry(UUID.randomUUID(), tx, wallet, "C", 125)));
            chain.advanceHead(pair.getLast());
            Connection connection = DataSourceUtils.getConnection(source);
            try {
                var tip = CheckpointWriter.verify(connection, key, genesis, Clock.systemUTC());
                assertEquals(pair.getLast().id(), tip.entryId());
                assertEquals(tip, CheckpointWriter.verify(connection, key, tip, Clock.systemUTC()));
                var stale = new CheckpointStore.Anchor(tip.sequence(), UUID.randomUUID(), tip.hash(), Instant.EPOCH);
                assertThrows(IllegalStateException.class,
                        () -> CheckpointWriter.verify(connection, key, stale, Clock.systemUTC()));
                var otherKey = new LedgerKeyProvider("AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=");
                assertThrows(IllegalStateException.class,
                        () -> CheckpointWriter.verify(connection, otherKey, genesis, Clock.systemUTC()));
            } catch (Exception e) {
                throw new AssertionError(e);
            } finally {
                DataSourceUtils.releaseConnection(connection, source);
            }
            status.setRollbackOnly();
        });
        assertEquals(0, db.queryForObject("SELECT count(*) FROM ledger_entries WHERE transaction_id=?",
                Integer.class, tx));
        assertEquals(0L, db.queryForObject("SELECT last_seq FROM chain_head WHERE id=1", Long.class));
    }
}
