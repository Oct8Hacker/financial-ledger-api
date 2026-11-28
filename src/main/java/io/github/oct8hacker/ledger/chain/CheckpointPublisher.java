package io.github.oct8hacker.ledger.chain;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** Narrow local publication command run as the archive identity through a fixed operator-installed wrapper. */
public final class CheckpointPublisher {
    private CheckpointPublisher() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 0) {
            throw new IllegalArgumentException("Publisher accepts a checkpoint on stdin only");
        }
        byte[] input = System.in.readNBytes(513);
        if (input.length > 512) {
            throw new IllegalArgumentException("Checkpoint too large");
        }
        String[] fields = new String(input, StandardCharsets.US_ASCII).split("\n", 2);
        int index = Integer.parseInt(fields[0]);
        var anchor = CheckpointStore.Anchor.decode(fields[1]);
        if (index < 0 || (index == 0) != (anchor.sequence() == 0)) {
            throw new IllegalArgumentException("Invalid checkpoint slot");
        }
        Path retained = Path.of("/var/lib/ledger-checkpoints/records");
        new CheckpointStore(retained).publish(Path.of("/var/lib/ledger-checkpoints/staging"), index, anchor);
    }
}
