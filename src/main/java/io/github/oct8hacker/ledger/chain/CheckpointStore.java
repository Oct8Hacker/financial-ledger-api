package io.github.oct8hacker.ledger.chain;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class CheckpointStore {
    public record Anchor(long sequence, UUID entryId, String hash, Instant recordedAt) {
        public Anchor {
            if (sequence < 0 || (sequence == 0) != (entryId == null) || !hash.matches("[0-9a-f]{64}")
                    || (sequence == 0 && !hash.equals("0".repeat(64))) || recordedAt == null) {
                throw new IllegalArgumentException("Invalid checkpoint");
            }
        }

        String encode() {
            return sequence + "|" + entryId + "|" + hash + "|" + recordedAt + "\n";
        }

        static Anchor decode(String record) {
            String[] fields = record.stripTrailing().split("\\|", -1);
            if (fields.length != 4) {
                throw new IllegalArgumentException("Incomplete checkpoint");
            }
            Anchor anchor = new Anchor(Long.parseLong(fields[0]),
                    "null".equals(fields[1]) ? null : UUID.fromString(fields[1]), fields[2], Instant.parse(fields[3]));
            if (!record.equals(anchor.encode())) {
                throw new IllegalArgumentException("Invalid checkpoint encoding");
            }
            return anchor;
        }
    }

    private final Path retained;

    public CheckpointStore(Path retained) {
        this.retained = retained;
    }

    private Path slot(int index) {
        return retained.resolve(String.format(Locale.ROOT, "%010d.anchor", index));
    }

    /** Capture names once, then read immutable records. Later publications belong to the next scan. */
    public List<Anchor> capture() throws IOException {
        List<Path> names;
        try (var stream = Files.list(retained)) {
            names = stream.sorted().toList();
        }
        List<Anchor> anchors = new ArrayList<>();
        long previous = -1;
        for (Path path : names) {
            if (!path.equals(slot(anchors.size())) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                    || Files.size(path) > 256) {
                throw new IOException("Invalid or missing checkpoint file");
            }
            Anchor anchor = Anchor.decode(Files.readString(path, StandardCharsets.US_ASCII));
            if (anchor.sequence() <= previous || (anchors.isEmpty() && anchor.sequence() != 0)) {
                throw new IOException("Invalid checkpoint sequence");
            }
            anchors.add(anchor);
            previous = anchor.sequence();
        }
        if (anchors.isEmpty()) {
            throw new IOException("Missing genesis checkpoint");
        }
        return List.copyOf(anchors);
    }

    /** Private staging on the same filesystem; a hard link publishes a complete record without replacement. */
    void publish(Path staging, int index, Anchor anchor) throws IOException {
        if (Files.isSameFile(staging, retained)) {
            throw new IOException("Use a separate staging directory");
        }
        Path temp = Files.createTempFile(staging, "checkpoint-", ".tmp");
        try {
            try (var out = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                ByteBuffer bytes = StandardCharsets.US_ASCII.encode(anchor.encode());
                while (bytes.hasRemaining()) {
                    out.write(bytes);
                }
                out.force(true);
            }
            if (temp.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("r--r-----"));
            }
            Files.createLink(slot(index), temp);
            if (temp.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                try (var directory = FileChannel.open(retained, StandardOpenOption.READ)) {
                    directory.force(true);
                }
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
