package io.github.oct8hacker.ledger.chain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Tag("FR-5.5")
class CheckpointStoreTest {
    @Test
    void retainsOriginalAndDetectsMissingGenesis(@TempDir Path dir) throws Exception {
        Path retained = Files.createDirectory(dir.resolve("retained"));
        Path stage = Files.createDirectory(dir.resolve("staging"));
        var store = new CheckpointStore(retained);
        var genesis = new CheckpointStore.Anchor(0, null, "0".repeat(64), Instant.EPOCH);
        var next = new CheckpointStore.Anchor(2, UUID.randomUUID(), "a".repeat(64), Instant.EPOCH.plusSeconds(1));
        assertThrows(IOException.class, store::capture);
        store.publish(stage, 0, genesis);
        var snapshot = store.capture();
        store.publish(stage, 1, next);
        assertThrows(IOException.class, () -> store.publish(stage, 1, genesis));
        assertEquals(List.of(genesis), snapshot);
        assertEquals(List.of(genesis, next), store.capture());
        Files.delete(retained.resolve("0000000000.anchor"));
        assertThrows(IOException.class, store::capture);
    }
}
