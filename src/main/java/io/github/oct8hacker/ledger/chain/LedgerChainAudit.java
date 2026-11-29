package io.github.oct8hacker.ledger.chain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.oct8hacker.ledger.chain.CheckpointStore.Anchor;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class LedgerChainAudit {
    public record Failure(String reason,
            @JsonProperty("entry_id") UUID entryId,
            @JsonProperty("expected_sequence") long expectedSequence,
            @JsonProperty("observed_sequence") Long observedSequence,
            @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty("missing_range") MissingRange missingRange,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @JsonProperty("missing_checkpoint") MissingCheckpoint checkpoint) {
        Failure(String reason, UUID entryId, long expected, Long observed) {
            this(reason, entryId, expected, observed, null, null);
        }
    }

    public record MissingRange(@JsonProperty("from_sequence") long fromSequence,
            @JsonProperty("to_sequence") long toSequence) {}

    public record MissingCheckpoint(long sequence, @JsonProperty("entry_id") UUID entryId) {}

    private final JdbcTemplate db;
    private final LedgerKeyProvider key;

    public LedgerChainAudit(JdbcTemplate db, LedgerKeyProvider key) {
        this.db = db;
        this.key = key;
    }

    /** Scan from genesis in the caller's existing reconciliation transaction. */
    public List<Failure> firstFailure(List<Anchor> anchors) {
        return db.execute((ConnectionCallback<List<Failure>>) connection -> verify(connection, anchors));
    }

    private List<Failure> verify(Connection connection, List<Anchor> anchors) throws SQLException {
        int checkpointIndex = 1;
        long sequence = 0;
        UUID lastId = null;
        byte[] previous = new byte[32];
        try (var query = connection.prepareStatement("""
                SELECT e.*, a.currency, a.account_type
                FROM ledger_entries e LEFT JOIN accounts a ON a.id = e.account_id
                ORDER BY e.chain_seq
                """)) {
            query.setFetchSize(512);
            try (var row = query.executeQuery()) {
                while (row.next()) {
                    long observed = row.getLong("chain_seq");
                    UUID id = row.getObject("id", UUID.class);
                    Anchor anchor = checkpointIndex < anchors.size() ? anchors.get(checkpointIndex) : null;
                    long expected = sequence + 1;
                    if (observed != expected) {
                        var checkpoint = anchor != null && anchor.sequence() < observed
                                ? new MissingCheckpoint(anchor.sequence(), anchor.entryId()) : null;
                        return List.of(new Failure("sequence_gap", id, expected, observed,
                                new MissingRange(expected, observed - 1), checkpoint));
                    }
                    if (!MessageDigest.isEqual(previous, row.getBytes("prev_hash"))) {
                        return List.of(new Failure("predecessor_mismatch", id, expected, observed));
                    }
                    byte[] calculated = recompute(row, previous, observed, id);
                    if (calculated == null) {
                        return List.of(new Failure("invalid_entry_metadata", id, expected, observed));
                    }
                    if (!MessageDigest.isEqual(calculated, row.getBytes("entry_hash"))) {
                        return List.of(new Failure("hash_mismatch", id, expected, observed));
                    }
                    if (anchor != null && anchor.sequence() == observed) {
                        if (!id.equals(anchor.entryId())
                                || !MessageDigest.isEqual(calculated, HexFormat.of().parseHex(anchor.hash()))) {
                            return List.of(new Failure("checkpoint_mismatch", id, expected, observed));
                        }
                        checkpointIndex++;
                    }
                    previous = calculated;
                    sequence = observed;
                    lastId = id;
                }
            }
        }
        if (checkpointIndex < anchors.size()) {
            Anchor missing = anchors.get(checkpointIndex);
            return List.of(new Failure("checkpoint_entry_missing", missing.entryId(), missing.sequence(), null));
        }
        try (var query = connection.prepareStatement("SELECT last_seq, last_hash FROM chain_head WHERE id = 1");
                var row = query.executeQuery()) {
            if (!row.next()) {
                return List.of(new Failure("head_mismatch", lastId, sequence, null));
            }
            long observedHead = row.getLong(1);
            if (sequence != observedHead || !MessageDigest.isEqual(previous, row.getBytes(2))) {
                UUID evidenceId = observedHead > sequence ? null : lastId;
                return List.of(new Failure("head_mismatch", evidenceId, sequence, observedHead));
            }
        }
        return List.of();
    }

    private byte[] recompute(ResultSet row, byte[] previous, long sequence, UUID id) throws SQLException {
        if (row.getInt("format_version") != 1 || row.getInt("key_id") != 1) {
            return null;
        }
        try {
            return key.hash(previous, sequence, id, row.getObject("transaction_id", UUID.class),
                    row.getString("account_type"), row.getObject("account_id", UUID.class),
                    row.getString("direction"), row.getLong("amount"), row.getString("currency"),
                    row.getTimestamp("created_at").toInstant());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
