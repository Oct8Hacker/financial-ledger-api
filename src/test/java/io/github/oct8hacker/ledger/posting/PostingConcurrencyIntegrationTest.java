package io.github.oct8hacker.ledger.posting;

import static io.github.oct8hacker.ledger.posting.PostingFixtures.newKey;
import static io.github.oct8hacker.ledger.posting.PostingFixtures.postedId;
import static io.github.oct8hacker.ledger.posting.PostingFixtures.reference;
import static io.github.oct8hacker.ledger.posting.PostingFixtures.status;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * ADR-002's concurrency confirmation cases (FR-3): many postings on the same wallets at once, each from its
 * own thread and connection, all released together. Balances must be exact and every success must have
 * exactly one debit/credit pair.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostingFixtures.Renderer.class)
@Tag("FR-3")
class PostingConcurrencyIntegrationTest {

    @Autowired
    private KeyedPosting keyed;
    @Autowired
    private PostingService posting;
    @Autowired
    private JdbcTemplate db;

    private PostingFixtures fixtures;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostingTestDatabase.register(registry);
    }

    @BeforeEach
    void setUp() {
        fixtures = new PostingFixtures(keyed, db);
    }

    @Test
    @Tag("FR-3.1")
    void twoConcurrentTransfersOfEightyFromAHundred() throws Exception {
        assertConcurrentSpend(10_000, 2, 8_000, 1);
    }

    @Test
    @Tag("FR-3.1")
    void twoConcurrentTransfersOfThirtyFromAHundred() throws Exception {
        assertConcurrentSpend(10_000, 2, 3_000, 2);
    }

    @Test
    @Tag("FR-3.1")
    void tenConcurrentTransfersOfThirtyFromAHundred() throws Exception {
        assertConcurrentSpend(10_000, 10, 3_000, 3);
    }

    @Test
    @Tag("FR-3.4")
    void opposingTransfersBetweenTwoWalletsAllSucceedWithoutADeadlockReachingTheCaller() throws Exception {
        UUID a = fixtures.fundedWallet("INR", 100_000);
        UUID b = fixtures.fundedWallet("INR", 100_000);
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            boolean forward = i % 2 == 0;
            tasks.add(() -> status(fixtures.transfer(newKey(), forward ? a : b, forward ? b : a, 100, reference())));
        }

        List<Integer> statuses = runTogether(tasks);

        assertThat(statuses).containsOnly(201).hasSize(20);
        assertThat(fixtures.balance(a)).isEqualTo(100_000).isEqualTo(fixtures.ledgerBalance(a));
        assertThat(fixtures.balance(b)).isEqualTo(100_000).isEqualTo(fixtures.ledgerBalance(b));
    }

    @Test
    @Tag("FR-3.5")
    void concurrentDepositsAndTransfersKeepTheChainLinearAndGapFree() throws Exception {
        UUID a = fixtures.fundedWallet("USD", 10_000);
        UUID b = fixtures.newWallet("USD");
        long headBefore = fixtures.headSequence();
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            tasks.add(i % 3 == 0
                    ? () -> status(fixtures.deposit(newKey(), b, 50, reference()))
                    : () -> status(fixtures.transfer(newKey(), a, b, 100, reference())));
        }

        assertThat(runTogether(tasks)).containsOnly(201);

        // Other test classes may post in between only sequentially, so check the stretch this test wrote.
        List<Long> sequences = db.queryForList(
                "SELECT chain_seq FROM ledger_entries WHERE chain_seq > ? ORDER BY chain_seq", Long.class, headBefore);
        assertThat(sequences).hasSize(24);
        for (int i = 0; i < sequences.size(); i++) {
            assertThat(sequences.get(i)).isEqualTo(headBefore + i + 1);
        }
        assertThat(db.queryForObject("SELECT count(*) FROM ledger_entries e JOIN ledger_entries p "
                + "ON p.entry_hash = e.prev_hash WHERE e.chain_seq > ? AND p.chain_seq = e.chain_seq - 1",
                Integer.class, headBefore)).as("each entry links to the one before it").isEqualTo(24);
        assertThat(fixtures.balance(b)).isEqualTo(4 * 50 + 8 * 100).isEqualTo(fixtures.ledgerBalance(b));
    }

    @Test
    @Tag("FR-4.4")
    void twoConcurrentReversalsOfOneTransferPostExactlyOne() throws Exception {
        UUID source = fixtures.fundedWallet("INR", 1_000);
        UUID destination = fixtures.newWallet("INR");
        UUID transfer = postedId(fixtures.transfer(newKey(), source, destination, 400, reference()));
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            tasks.add(() -> posting.reverse(new ReversalCommand(transfer), new AttemptTracker()).status());
        }

        assertThat(runTogether(tasks)).containsExactlyInAnyOrder(201, 422);
        assertThat(db.queryForObject("SELECT count(*) FROM transactions WHERE original_transfer_id = ?",
                Integer.class, transfer)).isEqualTo(1);
        assertThat(fixtures.balance(source)).isEqualTo(1_000);
    }

    /** {@code count} transfers of {@code amount} from a wallet holding {@code funds}: exactly {@code success}. */
    private void assertConcurrentSpend(long funds, int count, long amount, int success) throws Exception {
        UUID source = fixtures.fundedWallet("INR", funds);
        UUID destination = fixtures.newWallet("INR");
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            tasks.add(() -> status(fixtures.transfer(newKey(), source, destination, amount, reference())));
        }

        List<Integer> statuses = runTogether(tasks);

        assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(success);
        assertThat(statuses.stream().filter(s -> s == 422).count()).isEqualTo(count - success);
        assertThat(fixtures.balance(source)).isEqualTo(funds - success * amount)
                .isEqualTo(fixtures.ledgerBalance(source));
        assertThat(fixtures.balance(destination)).isEqualTo(success * amount)
                .isEqualTo(fixtures.ledgerBalance(destination));
        assertThat(db.queryForObject("SELECT count(*) FROM ledger_entries WHERE account_id = ? AND direction = 'C'",
                Integer.class, destination)).as("one credit per success").isEqualTo(success);
    }

    /** Starts every task at the same moment, each on its own thread, and returns their results. */
    private static <T> List<T> runTogether(List<Callable<T>> tasks) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(tasks.size());
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }
}
