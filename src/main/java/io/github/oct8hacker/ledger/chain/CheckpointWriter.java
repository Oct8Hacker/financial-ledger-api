package io.github.oct8hacker.ledger.chain;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import io.github.oct8hacker.ledger.chain.CheckpointStore.Anchor;

/** Separate operator process. No Spring context, migrations, application datasource or HTTP endpoint. */
public final class CheckpointWriter {
    private CheckpointWriter() {}

    private static final class IntegrityFailure extends IllegalStateException {
        IntegrityFailure(String message) {
            super(message);
        }
    }

    public static void main(String[] args) {
        try {
            if (args.length != 1 || !(args[0].equals("init") || args[0].equals("run"))) {
                throw new IllegalArgumentException("Expected init or run");
            }
            Path directory = Path.of("/var/lib/ledger-checkpoints/records");
            CheckpointStore store = new CheckpointStore(directory);
            boolean initialize = args[0].equals("init");
            List<Anchor> existing;
            if (initialize) {
                try (var files = Files.list(directory)) {
                    if (files.findAny().isPresent()) {
                        throw new IllegalStateException("Initialization requires empty retained storage");
                    }
                }
                existing = List.of();
            } else {
                existing = store.capture();
            }
            Clock clock = Clock.systemUTC();
            Anchor previous = existing.isEmpty() ? new Anchor(0, null, "0".repeat(64), clock.instant())
                    : existing.getLast();
            LedgerKeyProvider key = new LedgerKeyProvider(required("LEDGER_HMAC_KEY"));
            Anchor tip;
            try (Connection db = DriverManager.getConnection(required("CHECKPOINT_DB_URL"),
                    required("CHECKPOINT_DB_USER"), required("CHECKPOINT_DB_PASSWORD"))) {
                db.setReadOnly(true);
                db.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                db.setAutoCommit(false);
                tip = verify(db, key, previous, clock);
                db.commit();
            }
            int index = existing.size();
            if (initialize) {
                publish(index++, previous);
            }
            if (tip.sequence() > previous.sequence()) {
                publish(index, tip);
            }
            System.out.println("Latest retained checkpoint: " + tip.sequence() + " at " + tip.recordedAt());
        } catch (IntegrityFailure failure) {
            System.err.println("Checkpoint integrity failure: " + failure.getMessage());
            System.exit(2);
        } catch (Exception failure) {
            // Driver exceptions can include connection details. Keep operator output free of credentials.
            System.err.println("Checkpoint failed (" + failure.getClass().getSimpleName()
                    + "). Check storage, reader access, key configuration and ledger integrity.");
            System.exit(1);
        }
    }

    static Anchor verify(Connection db, LedgerKeyProvider key, Anchor previous, Clock clock) throws Exception {
        Anchor tip = previous;
        boolean found = previous.sequence() == 0;
        var hex = HexFormat.of();
        try (var query = db.prepareStatement("""
                SELECT e.*, a.currency, a.account_type FROM ledger_entries e JOIN accounts a ON a.id=e.account_id
                WHERE e.chain_seq >= ? ORDER BY e.chain_seq
                """)) {
            query.setLong(1, Math.max(1, previous.sequence()));
            query.setFetchSize(512);
            try (var row = query.executeQuery()) {
                while (row.next()) {
                    long seq = row.getLong("chain_seq");
                    UUID id = row.getObject("id", UUID.class);
                    byte[] prev = row.getBytes("prev_hash");
                    byte[] hash = key.hash(prev, seq, id, row.getObject("transaction_id", UUID.class),
                            row.getString("account_type"), row.getObject("account_id", UUID.class),
                            row.getString("direction"), row.getLong("amount"), row.getString("currency"),
                            row.getTimestamp("created_at").toInstant());
                    if (row.getInt("format_version") != 1 || row.getInt("key_id") != 1
                            || !MessageDigest.isEqual(hash, row.getBytes("entry_hash"))) {
                        throw new IntegrityFailure("Invalid entry at " + seq);
                    }
                    if (seq == previous.sequence()) {
                        found = id.equals(previous.entryId()) && MessageDigest.isEqual(hash, hex.parseHex(tip.hash()));
                    } else {
                        if (!found || seq != Math.incrementExact(tip.sequence())
                                || !MessageDigest.isEqual(prev, hex.parseHex(tip.hash()))) {
                            throw new IntegrityFailure("Broken checkpoint suffix at " + seq);
                        }
                        tip = new Anchor(seq, id, hex.formatHex(hash), clock.instant());
                    }
                }
            }
        }
        try (var query = db.createStatement();
                var row = query.executeQuery("SELECT last_seq,last_hash FROM chain_head WHERE id=1")) {
            if (!found || !row.next() || tip.sequence() != row.getLong(1)
                    || !MessageDigest.isEqual(hex.parseHex(tip.hash()), row.getBytes(2))) {
                throw new IntegrityFailure("Ledger head or retained anchor mismatch");
            }
        }
        return tip;
    }

    private static void publish(int slot, Anchor anchor) throws Exception {
        Process helper = new ProcessBuilder("/usr/bin/sudo", "-n", "-u", "ledger-archive",
                "/usr/local/libexec/ledger-publish-checkpoint").inheritIO()
                .redirectInput(ProcessBuilder.Redirect.PIPE).start();
        try (var input = helper.getOutputStream()) {
            input.write((slot + "\n" + anchor.encode()).getBytes(StandardCharsets.US_ASCII));
        }
        if (helper.waitFor() != 0) {
            throw new IllegalStateException("Checkpoint publication refused");
        }
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing operator configuration");
        }
        return value;
    }
}
