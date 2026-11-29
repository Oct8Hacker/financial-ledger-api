package io.github.oct8hacker.ledger.posting;

import static io.github.oct8hacker.ledger.posting.PostingFixtures.body;
import static io.github.oct8hacker.ledger.posting.PostingFixtures.newKey;
import static io.github.oct8hacker.ledger.posting.PostingFixtures.postedId;
import static io.github.oct8hacker.ledger.posting.PostingFixtures.reference;
import static io.github.oct8hacker.ledger.posting.PostingFixtures.response;
import static io.github.oct8hacker.ledger.posting.PostingFixtures.status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.oct8hacker.ledger.idempotency.ClaimResult;
import io.github.oct8hacker.ledger.idempotency.IdempotencyKey;
import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W3: deposits, transfers and reversals through the real chain (W5), idempotency (W4) and schema (W1),
 * against PostgreSQL, one posting at a time. Postings really commit, so every test uses its own wallets.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostingFixtures.Renderer.class, CommitFaults.class})
class PostingServiceIntegrationTest {

    @Autowired
    private KeyedPosting keyed;
    @Autowired
    private PostingService posting;
    @Autowired
    private PostingHooks hooks;
    @Autowired
    private JdbcTemplate db;
    @Autowired
    private PlatformTransactionManager manager;

    private PostingFixtures fixtures;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostingTestDatabase.register(registry);
    }

    @BeforeEach
    void setUp() {
        fixtures = new PostingFixtures(keyed, db);
    }

    @AfterEach
    void resetHooks() {
        hooks.reset();
        CommitFaults.disarm();
    }

    // ---- deposits and transfers (FR-1.7, FR-2.1, FR-1.9 to FR-1.11) --------------------------------

    @Test
    @Tag("FR-1.7")
    void aDepositCreditsTheWalletAndDebitsTheFundingAccount() {
        UUID wallet = fixtures.newWallet("INR");
        UUID funding = fixtures.fundingAccount("INR");
        long fundingBefore = fixtures.balance(funding);
        long headBefore = fixtures.headSequence();
        IdempotencyKey key = newKey();
        String reference = reference();

        PostingResult result = fixtures.deposit(key, wallet, 10_000, reference);

        assertThat(status(result)).isEqualTo(201);
        assertThat(fixtures.balance(wallet)).isEqualTo(10_000).isEqualTo(fixtures.ledgerBalance(wallet));
        assertThat(fixtures.balance(funding)).isEqualTo(fundingBefore - 10_000);
        assertThat(fixtures.headSequence()).isGreaterThanOrEqualTo(headBefore + 2);
        UUID id = postedId(result);
        assertThat(db.queryForObject("SELECT type || ':' || currency || ':' || reference_id FROM transactions "
                + "WHERE id = ?", String.class, id)).isEqualTo("deposit:INR:" + reference);
        assertThat(db.queryForList("SELECT direction || ':' || account_id FROM ledger_entries "
                + "WHERE transaction_id = ? ORDER BY chain_seq", String.class, id))
                .containsExactly("D:" + funding, "C:" + wallet);
        // The key is completed with the exact response, inside the same transaction (ADR-003).
        assertThat(db.queryForObject("SELECT status || ':' || response_status FROM idempotency_keys "
                + "WHERE key_hash = ?", String.class, (Object) key.hash())).isEqualTo("completed:201");
    }

    @Test
    @Tag("FR-2.1")
    void aTransferMovesMoneyBetweenWalletsOfOneCurrency() {
        UUID source = fixtures.fundedWallet("USD", 5_000);
        UUID destination = fixtures.newWallet("USD");

        PostingResult result = fixtures.transfer(newKey(), source, destination, 1_250, reference());

        assertThat(status(result)).isEqualTo(201);
        assertThat(response(result).location()).isEqualTo("/v1/transfers/" + postedId(result));
        assertThat(fixtures.balance(source)).isEqualTo(3_750).isEqualTo(fixtures.ledgerBalance(source));
        assertThat(fixtures.balance(destination)).isEqualTo(1_250).isEqualTo(fixtures.ledgerBalance(destination));
    }

    @Test
    @Tag("FR-1.11")
    void insufficientFundsIsAStoredRejectionWithNothingPosted() {
        UUID source = fixtures.fundedWallet("INR", 100);
        UUID destination = fixtures.newWallet("INR");
        long head = fixtures.headSequence();
        IdempotencyKey key = newKey();
        String reference = reference();

        PostingResult result = fixtures.transfer(key, source, destination, 101, reference);

        assertThat(status(result)).isEqualTo(422);
        assertThat(body(result)).contains("INSUFFICIENT_FUNDS");
        assertNothingPosted(reference, source, 100, destination, 0, head);
        // The rejection committed as the key's response, so a same-key retry replays it (FR-2.10).
        assertReplays(fixtures.transfer(key, source, destination, 101, reference), response(result));
    }

    @Test
    void aCurrencyMismatchIsRejected() {
        UUID source = fixtures.fundedWallet("INR", 1_000);
        UUID destination = fixtures.newWallet("USD");
        String reference = reference();

        PostingResult result = fixtures.transfer(newKey(), source, destination, 10, reference);

        assertThat(status(result)).isEqualTo(422);
        assertThat(body(result)).contains("CURRENCY_MISMATCH");
        assertThat(fixtures.transactionsWithReference(reference)).isZero();
    }

    @Test
    void anUnknownWalletIsAStored404() {
        UUID source = fixtures.fundedWallet("INR", 1_000);
        IdempotencyKey key = newKey();

        PostingResult result = fixtures.transfer(key, source, UUID.randomUUID(), 10, reference());
        PostingResult deposit = fixtures.deposit(newKey(), UUID.randomUUID(), 10, reference());

        assertThat(status(result)).isEqualTo(404);
        assertThat(status(deposit)).isEqualTo(404);
        assertThat(fixtures.balance(source)).isEqualTo(1_000);
        assertThat(fixtures.claimRows(key)).isEqualTo(1);
    }

    @Test
    void aFundingAccountCannotBeUsedAsAWallet() {
        UUID source = fixtures.fundedWallet("INR", 1_000);

        PostingResult result = fixtures.transfer(newKey(), source, fixtures.fundingAccount("INR"), 10, reference());

        assertThat(status(result)).isEqualTo(404);
        assertThat(fixtures.balance(source)).isEqualTo(1_000);
    }

    @Test
    void aTransferToTheSameWalletIsRejected() {
        UUID wallet = fixtures.fundedWallet("INR", 1_000);

        PostingResult result = fixtures.transfer(newKey(), wallet, wallet, 10, reference());

        assertThat(status(result)).isEqualTo(422);
        assertThat(body(result)).contains("SAME_WALLET");
    }

    // ---- reference_id (FR-2.11, FR-2.12) -------------------------------------------------------------

    @Test
    @Tag("FR-2.12")
    void aNewKeyWithTheSameReferenceAndPayloadReplaysTheOriginalBeforeTheBalanceCheck() {
        UUID source = fixtures.fundedWallet("INR", 10_000);
        UUID destination = fixtures.newWallet("INR");
        String reference = reference();
        UUID original = postedId(fixtures.transfer(newKey(), source, destination, 8_000, reference));
        // Spend the rest, so a new posting would now be rejected for insufficient funds.
        assertThat(status(fixtures.transfer(newKey(), source, destination, 2_000, reference()))).isEqualTo(201);
        long head = fixtures.headSequence();

        PostingResult replay = fixtures.transfer(newKey(), source, destination, 8_000, reference);
        PostingResult changed = fixtures.transfer(newKey(), source, destination, 7_000, reference);

        assertThat(status(replay)).isEqualTo(200);
        assertThat(body(replay)).contains(original.toString());
        assertThat(status(changed)).isEqualTo(422);
        assertThat(body(changed)).contains("REFERENCE_ID_REUSED");
        assertThat(fixtures.transactionsWithReference(reference)).isEqualTo(1);
        assertThat(fixtures.headSequence()).isEqualTo(head);
        assertThat(fixtures.balance(source)).isZero();
    }

    @Test
    @Tag("FR-2.4")
    void aSameKeyRetryReplaysTheStoredBytesWithoutPostingAgain() {
        UUID source = fixtures.fundedWallet("INR", 1_000);
        UUID destination = fixtures.newWallet("INR");
        IdempotencyKey key = newKey();
        String reference = reference();
        StoredResponse first = response(fixtures.transfer(key, source, destination, 300, reference));

        PostingResult again = fixtures.transfer(key, source, destination, 300, reference);

        assertReplays(again, first);
        assertThat(fixtures.balance(source)).isEqualTo(700);
    }

    // ---- reversals (FR-4.3 to FR-4.7) ----------------------------------------------------------------

    @Test
    @Tag("FR-4.4")
    void aTransferIsReversedOnceAndTheReversalRestoresBothBalances() {
        UUID source = fixtures.fundedWallet("INR", 1_000);
        UUID destination = fixtures.newWallet("INR");
        UUID transfer = postedId(fixtures.transfer(newKey(), source, destination, 400, reference()));

        StoredResponse reversal = posting.reverse(new ReversalCommand(transfer), new AttemptTracker());
        StoredResponse again = posting.reverse(new ReversalCommand(transfer), new AttemptTracker());

        assertThat(reversal.status()).isEqualTo(201);
        assertThat(fixtures.balance(source)).isEqualTo(1_000).isEqualTo(fixtures.ledgerBalance(source));
        assertThat(fixtures.balance(destination)).isZero().isEqualTo(fixtures.ledgerBalance(destination));
        assertThat(db.queryForObject("SELECT original_transfer_id FROM transactions WHERE type = 'reversal' "
                + "AND original_transfer_id = ?", UUID.class, transfer)).isEqualTo(transfer);
        assertThat(again.status()).isEqualTo(422);
        assertThat(new String(again.body())).contains("ALREADY_REVERSED");
    }

    @Test
    @Tag("FR-4.5")
    void depositsReversalsAndUnknownTransfersCannotBeReversed() {
        UUID wallet = fixtures.fundedWallet("INR", 1_000);
        UUID deposit = db.queryForObject("SELECT transaction_id FROM ledger_entries WHERE account_id = ?",
                UUID.class, wallet);
        UUID destination = fixtures.newWallet("INR");
        UUID transfer = postedId(fixtures.transfer(newKey(), wallet, destination, 100, reference()));
        StoredResponse reversal = posting.reverse(new ReversalCommand(transfer), new AttemptTracker());
        UUID reversalId = db.queryForObject("SELECT id FROM transactions WHERE original_transfer_id = ?",
                UUID.class, transfer);

        assertThat(reversal.status()).isEqualTo(201);
        assertThat(posting.reverse(new ReversalCommand(deposit), new AttemptTracker()).status()).isEqualTo(422);
        assertThat(posting.reverse(new ReversalCommand(reversalId), new AttemptTracker()).status()).isEqualTo(422);
        assertThat(posting.reverse(new ReversalCommand(UUID.randomUUID()), new AttemptTracker()).status())
                .isEqualTo(404);
    }

    @Test
    @Tag("FR-4.6")
    void aReversalTheDestinationCannotCoverIsRejectedAndTheTransferStaysEligible() {
        UUID source = fixtures.fundedWallet("INR", 1_000);
        UUID destination = fixtures.newWallet("INR");
        UUID other = fixtures.newWallet("INR");
        UUID transfer = postedId(fixtures.transfer(newKey(), source, destination, 600, reference()));
        assertThat(status(fixtures.transfer(newKey(), destination, other, 500, reference()))).isEqualTo(201);

        StoredResponse rejected = posting.reverse(new ReversalCommand(transfer), new AttemptTracker());
        assertThat(rejected.status()).isEqualTo(422);
        assertThat(new String(rejected.body())).contains("INSUFFICIENT_FUNDS");

        assertThat(status(fixtures.transfer(newKey(), other, destination, 500, reference()))).isEqualTo(201);
        assertThat(posting.reverse(new ReversalCommand(transfer), new AttemptTracker()).status()).isEqualTo(201);
        assertThat(fixtures.balance(source)).isEqualTo(1_000);
    }

    // ---- failures, retries and lost claims (ADR-002 §4, ADR-003 §4, TQ-2) ---------------------------

    @Test
    @Tag("TQ-2")
    void aFailureAfterTheBalanceUpdateRollsEverythingBackAndReleasesTheClaim() {
        UUID source = fixtures.fundedWallet("INR", 1_000);
        UUID destination = fixtures.newWallet("INR");
        long head = fixtures.headSequence();
        IdempotencyKey key = newKey();
        String reference = reference();
        hooks.setAfterBalanceUpdate(() -> {
            throw new IllegalStateException("injected failure");
        });

        assertThatThrownBy(() -> fixtures.transfer(key, source, destination, 400, reference))
                .isInstanceOf(IllegalStateException.class).hasMessage("injected failure");

        assertNothingPosted(reference, source, 1_000, destination, 0, head);
        assertThat(fixtures.claimRows(key)).as("released after a known rollback").isZero();
    }

    @Test
    @Tag("FR-3.4")
    void anInjectedDeadlockIsRetriedAndPostsExactlyOnce() {
        assertRetriedOnce(new PessimisticLockingFailureException("deadlock",
                new SQLException("deadlock detected", "40P01")));
    }

    @Test
    @Tag("FR-3.4")
    void aWrappedSerializationFailureIsRetriedByItsSqlState() {
        assertRetriedOnce(new RuntimeException("wrapped", new SQLException("could not serialize", "40001")));
    }

    @Test
    void anotherSqlStateIsNotRetried() {
        UUID source = fixtures.fundedWallet("INR", 1_000);
        UUID destination = fixtures.newWallet("INR");
        AtomicInteger attempts = new AtomicInteger();
        hooks.setAttemptStarted(attempts::incrementAndGet);
        hooks.setAfterHeadLock(() -> {
            throw new DataAccessResourceFailureException("other", new SQLException("other", "08006"));
        });

        assertThatThrownBy(() -> fixtures.transfer(newKey(), source, destination, 1, reference()))
                .isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(attempts).hasValue(1);
    }

    @Test
    @Tag("FR-3.4")
    void aLockTimeoutMakesOneAttemptAndCommitsNothing() throws Exception {
        UUID source = fixtures.fundedWallet("INR", 1_000);
        UUID destination = fixtures.newWallet("INR");
        long head = fixtures.headSequence();
        String reference = reference();
        IdempotencyKey key = newKey();
        AtomicInteger attempts = new AtomicInteger();
        hooks.setAttemptStarted(attempts::incrementAndGet);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Void> holder = CompletableFuture.runAsync(() ->
                new TransactionTemplate(manager).executeWithoutResult(status -> {
                    db.queryForList("SELECT id FROM accounts WHERE id = ? FOR UPDATE", source);
                    locked.countDown();
                    await(release);
                }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
        try {
            assertThatThrownBy(() -> fixtures.transfer(key, source, destination, 100, reference))
                    .satisfies(ex -> assertThat(sqlState(ex)).isEqualTo("55P03"));
        } finally {
            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
        }
        assertThat(attempts).as("55P03 is not retried").hasValue(1);
        assertNothingPosted(reference, source, 1_000, destination, 0, head);
        assertThat(fixtures.claimRows(key)).isZero();
    }

    @Test
    @Tag("FR-2.10")
    void aClaimLostOnceIsReclaimedAndPostsExactlyOnce() {
        UUID source = fixtures.fundedWallet("INR", 1_000);
        UUID destination = fixtures.newWallet("INR");
        IdempotencyKey key = newKey();
        String reference = reference();
        AtomicInteger losses = new AtomicInteger();
        hooks.setAfterHeadLock(() -> {
            if (losses.getAndIncrement() == 0) {
                deleteClaimOutsideThePosting(key);
            }
        });

        PostingResult result = fixtures.transfer(key, source, destination, 250, reference);

        assertThat(status(result)).isEqualTo(201);
        assertThat(fixtures.transactionsWithReference(reference)).isEqualTo(1);
        assertThat(fixtures.balance(source)).isEqualTo(750);
    }

    @Test
    @Tag("FR-2.10")
    void aClaimLostOnEveryAttemptEndsIn503WithNothingCommitted() {
        UUID source = fixtures.fundedWallet("INR", 1_000);
        UUID destination = fixtures.newWallet("INR");
        long head = fixtures.headSequence();
        IdempotencyKey key = newKey();
        String reference = reference();
        AtomicInteger attempts = new AtomicInteger();
        hooks.setAttemptStarted(attempts::incrementAndGet);
        hooks.setAfterHeadLock(() -> deleteClaimOutsideThePosting(key));

        PostingResult result = fixtures.transfer(key, source, destination, 250, reference);

        assertThat(result).isEqualTo(new PostingResult.NotClaimed(new ClaimResult.Unavailable()));
        assertThat(attempts).as("one posting per claim, three inserts in the request budget").hasValue(3);
        assertNothingPosted(reference, source, 1_000, destination, 0, head);
    }

    // ---- COMMIT failures and the funding account (PR #55 review) -------------------------------------
    //
    // The first three tests are fault-injection tests of the commit classifier: the failure is thrown from
    // beforeCommit, after the posting body finished but before JDBC sends COMMIT, so the transaction really
    // rolls back. They check which errors release the claim and which keep it. The fourth covers the other
    // recovery outcome: the server commits and only the acknowledgement is lost.

    @Test
    @Tag("FR-2.10")
    void classifierFaultARejectedCommitOnEveryAttemptReleasesTheClaim() {
        UUID source = fixtures.fundedWallet("INR", 1_000);
        UUID destination = fixtures.newWallet("INR");
        long head = fixtures.headSequence();
        IdempotencyKey key = newKey();
        String reference = reference();
        AtomicInteger attempts = new AtomicInteger();
        hooks.setAttemptStarted(attempts::incrementAndGet);
        failBeforeJdbcCommitWith(new SQLException("could not serialize access", "40001"));

        assertThatThrownBy(() -> fixtures.transfer(key, source, destination, 100, reference))
                .satisfies(ex -> assertThat(sqlState(ex)).isEqualTo("40001"));

        assertThat(attempts).as("40001 at COMMIT is retried, 3 attempts").hasValue(3);
        assertNothingPosted(reference, source, 1_000, destination, 0, head);
        assertThat(fixtures.claimRows(key)).as("the server confirmed the rollback: released").isZero();
    }

    @Test
    @Tag("FR-2.10")
    void classifierFaultAConnectionErrorAtCommitKeepsTheClaim() {
        UUID source = fixtures.fundedWallet("INR", 1_000);
        UUID destination = fixtures.newWallet("INR");
        long head = fixtures.headSequence();
        IdempotencyKey key = newKey();
        String reference = reference();
        failBeforeJdbcCommitWith(new SQLException("connection lost", "08006"));

        assertThatThrownBy(() -> fixtures.transfer(key, source, destination, 100, reference))
                .isInstanceOf(CommitOutcomeUnknownException.class);

        assertNothingPosted(reference, source, 1_000, destination, 0, head);
        assertThat(fixtures.claimRows(key)).as("outcome unknown: the claim stays for replay or takeover").isEqualTo(1);
    }

    @Test
    @Tag("FR-2.10")
    void classifierFaultStatementCompletionUnknownKeepsTheClaim() {
        UUID source = fixtures.fundedWallet("INR", 1_000);
        UUID destination = fixtures.newWallet("INR");
        long head = fixtures.headSequence();
        IdempotencyKey key = newKey();
        String reference = reference();
        AtomicInteger attempts = new AtomicInteger();
        hooks.setAttemptStarted(attempts::incrementAndGet);
        failBeforeJdbcCommitWith(new SQLException("statement completion unknown", "40003"));

        assertThatThrownBy(() -> fixtures.transfer(key, source, destination, 100, reference))
                .isInstanceOf(CommitOutcomeUnknownException.class);

        assertThat(attempts).as("40003 is not retried").hasValue(1);
        assertNothingPosted(reference, source, 1_000, destination, 0, head);
        assertThat(fixtures.claimRows(key)).as("40003 does not prove a rollback: the claim stays").isEqualTo(1);
    }

    @Test
    @Tag("FR-2.4")
    @Tag("FR-2.10")
    void aCommitWhoseAcknowledgementIsLostReplaysWithoutASecondPosting() {
        UUID source = fixtures.fundedWallet("INR", 1_000);
        UUID destination = fixtures.newWallet("INR");
        long head = fixtures.headSequence();
        IdempotencyKey key = newKey();
        String reference = reference();
        hooks.setAfterBalanceUpdate(CommitFaults::loseNextCommitAcknowledgement);

        assertThatThrownBy(() -> fixtures.transfer(key, source, destination, 100, reference))
                .as("the caller cannot know the commit succeeded").isInstanceOf(CommitOutcomeUnknownException.class);
        hooks.reset();

        assertThat(fixtures.transactionsWithReference(reference)).as("the server did commit").isEqualTo(1);
        assertThat(fixtures.balance(source)).isEqualTo(900).isEqualTo(fixtures.ledgerBalance(source));
        assertThat(fixtures.balance(destination)).isEqualTo(100).isEqualTo(fixtures.ledgerBalance(destination));
        assertThat(fixtures.headSequence()).isGreaterThan(head);
        long headAfterCommit = fixtures.headSequence();

        PostingResult retry = fixtures.transfer(key, source, destination, 100, reference);

        assertThat(retry).isInstanceOf(PostingResult.NotClaimed.class);
        ClaimResult claim = ((PostingResult.NotClaimed) retry).result();
        assertThat(claim).as("same key: the completed response is replayed").isInstanceOf(ClaimResult.Replay.class);
        StoredResponse replayed = ((ClaimResult.Replay) claim).response();
        assertThat(replayed.status()).isEqualTo(201);
        UUID committed = db.queryForObject("SELECT id FROM transactions WHERE reference_id = ?", UUID.class,
                reference);
        assertThat(new String(replayed.body(), java.nio.charset.StandardCharsets.UTF_8))
                .as("the response stored by the committed posting").contains(committed.toString());
        assertThat(replayed.location()).isEqualTo("/v1/transfers/" + committed);
        assertThat(fixtures.transactionsWithReference(reference)).as("no second posting").isEqualTo(1);
        assertThat(fixtures.balance(source)).isEqualTo(900);
        assertThat(fixtures.headSequence()).isEqualTo(headAfterCommit);
    }

    @Test
    @Tag("FR-1.7")
    void aMissingFundingAccountIsAStored404WithNoLedgerWrites() {
        UUID wallet = fixtures.newWallet("USD");
        UUID funding = fixtures.fundingAccount("USD");
        long head = fixtures.headSequence();
        long fundingBalance = fixtures.balance(funding);
        IdempotencyKey key = newKey();
        String reference = reference();
        PostingTestDatabase.ownerExecute("DELETE FROM funding_accounts WHERE currency = 'USD'");
        try {
            PostingResult result = fixtures.deposit(key, wallet, 500, reference);

            assertThat(status(result)).isEqualTo(404);
            assertThat(body(result)).contains("FUNDING_ACCOUNT_NOT_FOUND");
            assertReplays(fixtures.deposit(key, wallet, 500, reference), response(result));
            assertThat(fixtures.transactionsWithReference(reference)).isZero();
            assertThat(fixtures.balance(wallet)).isZero();
            assertThat(fixtures.balance(funding)).isEqualTo(fundingBalance);
            assertThat(fixtures.headSequence()).isEqualTo(head);
        } finally {
            PostingTestDatabase.ownerExecute("INSERT INTO funding_accounts (account_id, currency) VALUES ('"
                    + funding + "', 'USD')");
        }
    }

    // ---- helpers -------------------------------------------------------------------------------------

    /** A same-key replay of exactly the stored status, body bytes and Location (FR-2.4). */
    private static void assertReplays(PostingResult result, StoredResponse expected) {
        assertThat(result).isInstanceOf(PostingResult.NotClaimed.class);
        ClaimResult claim = ((PostingResult.NotClaimed) result).result();
        assertThat(claim).isInstanceOf(ClaimResult.Replay.class);
        StoredResponse replayed = ((ClaimResult.Replay) claim).response();
        assertThat(replayed.status()).isEqualTo(expected.status());
        assertThat(replayed.body()).isEqualTo(expected.body());
        assertThat(replayed.location()).isEqualTo(expected.location());
    }

    private void assertRetriedOnce(RuntimeException injected) {
        UUID source = fixtures.fundedWallet("INR", 1_000);
        UUID destination = fixtures.newWallet("INR");
        String reference = reference();
        AtomicInteger attempts = new AtomicInteger();
        hooks.setAttemptStarted(attempts::incrementAndGet);
        hooks.setAfterHeadLock(() -> {
            if (attempts.get() == 1) {
                throw injected;
            }
        });

        PostingResult result = fixtures.transfer(newKey(), source, destination, 300, reference);

        assertThat(status(result)).isEqualTo(201);
        assertThat(attempts).hasValue(2);
        assertThat(fixtures.transactionsWithReference(reference)).isEqualTo(1);
        assertThat(fixtures.balance(source)).isEqualTo(700);
    }

    /**
     * Fault injection for the classifier: fails every attempt in beforeCommit, after the posting body finished
     * but before JDBC sends COMMIT, so Spring rolls the transaction back. It does not model a lost
     * acknowledgement after a successful commit; {@link CommitFaults} does that.
     */
    private void failBeforeJdbcCommitWith(SQLException error) {
        hooks.setAfterBalanceUpdate(() -> TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void beforeCommit(boolean readOnly) {
                        throw new DataAccessResourceFailureException("commit failed", error);
                    }
                }));
    }

    private void assertNothingPosted(String reference, UUID source, long sourceBalance, UUID destination,
            long destinationBalance, long headBefore) {
        assertThat(fixtures.transactionsWithReference(reference)).isZero();
        assertThat(fixtures.balance(source)).isEqualTo(sourceBalance).isEqualTo(fixtures.ledgerBalance(source));
        assertThat(fixtures.balance(destination)).isEqualTo(destinationBalance)
                .isEqualTo(fixtures.ledgerBalance(destination));
        assertThat(fixtures.headSequence()).as("chain head unchanged by this test").isEqualTo(headBefore);
    }

    /** As if the lease expired and another request took over: delete the row in its own transaction. */
    private void deleteClaimOutsideThePosting(IdempotencyKey key) {
        TransactionTemplate separate = new TransactionTemplate(manager);
        separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        separate.executeWithoutResult(status ->
                db.update("DELETE FROM idempotency_keys WHERE key_hash = ?", (Object) key.hash()));
    }

    private static String sqlState(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null) {
                return sql.getSQLState();
            }
        }
        return null;
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
