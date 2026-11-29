package io.github.oct8hacker.ledger.reconciliation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.oct8hacker.ledger.chain.CheckpointStore;
import io.github.oct8hacker.ledger.chain.CheckpointStore.Anchor;
import io.github.oct8hacker.ledger.chain.LedgerChain;
import io.github.oct8hacker.ledger.chain.LedgerChainAudit;
import io.github.oct8hacker.ledger.security.AdminKey;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Tag("FR-5")
class ReconciliationIntegrationTest {
    private static final Anchor GENESIS = new Anchor(0, null, "0".repeat(64), Instant.EPOCH);

    @Autowired
    private JdbcTemplate db;

    @Autowired
    private LedgerChain chain;

    @Autowired
    private Environment environment;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private PlatformTransactionManager manager;

    @MockitoBean
    private CheckpointStore checkpoints;

    @MockitoSpyBean
    private LedgerChainAudit audit;

    @BeforeEach
    void retainedGenesis() throws Exception {
        when(checkpoints.capture()).thenReturn(List.of(GENESIS));
    }

    @Test
    @Tag("FR-5.6")
    void cleanLedgerUsesOneReadOnlyRepeatableReadSnapshot() throws Exception {
        var concurrentCommit = new AtomicReference<String>();
        when(checkpoints.capture()).thenAnswer(invocation -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            return List.of(GENESIS);
        });
        doAnswer(invocation -> {
            assertEquals("repeatable read", db.queryForObject("SHOW transaction_isolation", String.class));
            assertEquals("on", db.queryForObject("SHOW transaction_read_only", String.class));
            // Commit a separate transaction after the first scan reads. Allocate an ID without
            // persisting any fixture data so other tests still get an empty committed ledger.
            var writer = new TransactionTemplate(manager);
            writer.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            String xid = writer.execute(status -> db.queryForObject("SELECT pg_current_xact_id()::text", String.class));
            concurrentCommit.set(xid);
            assertFalse(visibleInCurrentSnapshot(xid));
            return invocation.callRealMethod();
        }).when(audit).firstFailure(anyList());

        reconcile().andExpect(jsonPath("$.status").value("ok"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.snapshot_time").isString())
                .andExpect(jsonPath("$.latest_checkpoint_time").value("1970-01-01T00:00:00Z"))
                .andExpect(jsonPath("$.checks.length()").value(4))
                .andExpect(jsonPath("$.checks[0].result").value("pass"))
                .andExpect(jsonPath("$.checks[1].result").value("pass"))
                .andExpect(jsonPath("$.checks[2].result").value("pass"))
                .andExpect(jsonPath("$.checks[3].result").value("pass"));
        assertTrue(visibleInCurrentSnapshot(concurrentCommit.get()));
    }

    @Test
    @Transactional
    @Tag("FR-5.2")
    void verifiesPostedPairAndIncludesEmptyWallet() throws Exception {
        long before = db.queryForObject("SELECT count(*) FROM wallets", Long.class);
        wallet("INR", 0);
        var pair = deposit("USD");
        var last = pair.getLast();
        var anchor = new Anchor(last.sequence(), last.id(), last.hashHex(), Instant.parse("2026-11-29T00:00:00Z"));
        when(checkpoints.capture()).thenReturn(List.of(GENESIS, anchor));

        reconcile().andExpect(jsonPath("$.status").value("ok"))
                .andExpect(jsonPath("$.wallets_checked").value(before + 2))
                .andExpect(jsonPath("$.currency_totals[0].currency").value("INR"))
                .andExpect(jsonPath("$.currency_totals[1].currency").value("USD"))
                .andExpect(jsonPath("$.currency_totals[1].total_debits").value(125))
                .andExpect(jsonPath("$.currency_totals[1].total_credits").value(125))
                .andExpect(jsonPath("$.latest_checkpoint_time").value("2026-11-29T00:00:00Z"));
    }

    @Test
    @Transactional
    @Tag("FR-5.8")
    void capsWalletAndTransactionDetailsButReportsTotalFailures() throws Exception {
        for (int i = 0; i < 101; i++) {
            wallet("INR", 500);
        }
        db.update("""
                INSERT INTO transactions(id,type,currency,reference_id,request_fingerprint,created_at)
                SELECT gen_random_uuid(), 'deposit', 'INR', gen_random_uuid()::text, ?, now()
                FROM generate_series(1,101)
                """, new byte[32]);

        reconcile().andExpect(jsonPath("$.status").value("mismatch"))
                .andExpect(jsonPath("$.checks[1].failure_count").value(101))
                .andExpect(jsonPath("$.checks[1].failures.length()").value(100))
                .andExpect(jsonPath("$.checks[1].failures[0].difference").value(500))
                .andExpect(jsonPath("$.checks[2].failure_count").value(101))
                .andExpect(jsonPath("$.checks[2].failures.length()").value(100))
                .andExpect(jsonPath("$.checks[2].failures[0].transaction_id").isString());
    }

    @Test
    @Transactional
    @Tag("FR-5.4")
    void oppositeCurrencyImbalancesDoNotCancel() throws Exception {
        UUID tx = transaction("INR");
        UUID debit = funding("INR");
        UUID credit = wallet("USD", 125);
        long sequence = db.queryForObject("SELECT last_seq FROM chain_head", Long.class);
        db.update("""
                INSERT INTO ledger_entries(id,transaction_id,account_id,direction,amount,chain_seq,
                    prev_hash,entry_hash,format_version,key_id,created_at)
                VALUES (gen_random_uuid(),?,?,'D',125,?,?,?,1,1,now()),
                       (gen_random_uuid(),?,?,'C',125,?,?,?,1,1,now())
                """, tx, debit, sequence + 1, new byte[32], filledHash(1),
                tx, credit, sequence + 2, filledHash(1), filledHash(2));

        reconcile().andExpect(jsonPath("$.status").value("mismatch"))
                .andExpect(jsonPath("$.checks[0].failure_count").value(2))
                .andExpect(jsonPath("$.checks[0].failures[0].total_debits").value(125))
                .andExpect(jsonPath("$.checks[0].failures[1].total_credits").value(125))
                .andExpect(jsonPath("$.checks[2].failures[0].transaction_id").value(tx.toString()))
                .andExpect(jsonPath("$.checks[3].failures[0].reason").value("hash_mismatch"));
    }

    @Test
    @Transactional
    @Tag("FR-5.5")
    void missingCheckpointedSuffixFailsEvenWhenTotalsAndHeadAgree() throws Exception {
        var last = deposit("INR").getLast();
        var missing = new Anchor(last.sequence() + 2, UUID.randomUUID(), "a".repeat(64), Instant.now());
        when(checkpoints.capture()).thenReturn(List.of(GENESIS, missing));

        reconcile().andExpect(jsonPath("$.status").value("mismatch"))
                .andExpect(jsonPath("$.checks[0].result").value("pass"))
                .andExpect(jsonPath("$.checks[1].result").value("pass"))
                .andExpect(jsonPath("$.checks[2].result").value("pass"))
                .andExpect(jsonPath("$.checks[3].failure_count").value(1))
                .andExpect(jsonPath("$.checks[3].failures[0].reason").value("checkpoint_entry_missing"))
                .andExpect(jsonPath("$.checks[3].failures[0].entry_id").value(missing.entryId().toString()));
    }

    @Test
    @Transactional
    @Tag("FR-4.8")
    void reportsWholeMiddleGapAndRetainsMissingCheckpointEvidence() throws Exception {
        long prefix = deposit("INR").getLast().sequence();
        var missing = new Anchor(prefix + 2, UUID.randomUUID(), "a".repeat(64), Instant.EPOCH.plusSeconds(1));
        var survivingId = UUID.randomUUID();
        db.update("""
                INSERT INTO ledger_entries(id,transaction_id,account_id,direction,amount,chain_seq,
                    prev_hash,entry_hash,format_version,key_id,created_at)
                VALUES (?,?,?,'D',125,?,?,?,1,1,now())
                """, survivingId, transaction("INR"), funding("INR"), prefix + 4, filledHash(1), filledHash(2));
        when(checkpoints.capture()).thenReturn(List.of(GENESIS, missing));

        String failure = "$.checks[3].failures[0]";
        reconcile().andExpect(jsonPath("$.status").value("mismatch"))
                .andExpect(jsonPath("$.checks[3].failure_count").value(1))
                .andExpect(jsonPath(failure + ".reason").value("sequence_gap"))
                .andExpect(jsonPath(failure + ".entry_id").value(survivingId.toString()))
                .andExpect(jsonPath(failure + ".observed_sequence").value(prefix + 4))
                .andExpect(jsonPath(failure + ".missing_range.from_sequence").value(prefix + 1))
                .andExpect(jsonPath(failure + ".missing_range.to_sequence").value(prefix + 3))
                .andExpect(jsonPath(failure + ".missing_checkpoint.sequence").value(missing.sequence()))
                .andExpect(jsonPath(failure + ".missing_checkpoint.entry_id").value(missing.entryId().toString()));
    }

    private boolean visibleInCurrentSnapshot(String xid) {
        return Boolean.TRUE.equals(db.queryForObject(
                "SELECT pg_visible_in_snapshot(CAST(? AS xid8), pg_current_snapshot())", Boolean.class, xid));
    }

    private ResultActions reconcile() throws Exception {
        return mvc.perform(get("/v1/reconciliation")
                        .header(AdminKey.HEADER, environment.getRequiredProperty("LEDGER_ADMIN_KEY")))
                .andExpect(status().isOk());
    }

    private List<LedgerChain.ChainedEntry> deposit(String currency) {
        UUID funding = funding(currency);
        UUID wallet = wallet(currency, 0);
        db.queryForList("SELECT id FROM accounts WHERE id IN (?,?) ORDER BY id FOR UPDATE", funding, wallet);
        chain.lockHead();
        UUID tx = transaction(currency);
        var pair = chain.append(List.of(new LedgerChain.NewEntry(UUID.randomUUID(), tx, funding, "D", 125),
                new LedgerChain.NewEntry(UUID.randomUUID(), tx, wallet, "C", 125)));
        db.update("UPDATE accounts SET stored_balance=stored_balance-125 WHERE id=?", funding);
        db.update("UPDATE accounts SET stored_balance=stored_balance+125 WHERE id=?", wallet);
        chain.advanceHead(pair.getLast());
        return pair;
    }

    private UUID wallet(String currency, long balance) {
        UUID user = UUID.randomUUID();
        UUID wallet = UUID.randomUUID();
        db.update("INSERT INTO users VALUES (?,now())", user);
        db.update("INSERT INTO accounts(id,account_type,currency,stored_balance) VALUES (?,'wallet',?,?)",
                wallet, currency, balance);
        db.update("INSERT INTO wallets(account_id,currency,user_id) VALUES (?,?,?)", wallet, currency, user);
        return wallet;
    }

    private UUID funding(String currency) {
        return db.queryForObject("SELECT account_id FROM funding_accounts WHERE currency=?", UUID.class, currency);
    }

    private UUID transaction(String currency) {
        UUID id = UUID.randomUUID();
        db.update("""
                INSERT INTO transactions(id,type,currency,reference_id,request_fingerprint,created_at)
                VALUES (?,'deposit',?,?,?,now())
                """, id, currency, id.toString(), new byte[32]);
        return id;
    }

    private static byte[] filledHash(int value) {
        byte[] hash = new byte[32];
        hash[0] = (byte) value;
        return hash;
    }
}
