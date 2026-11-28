package io.github.oct8hacker.ledger.chain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface LedgerChain {
    record NewEntry(UUID id, UUID transactionId, UUID accountId, String direction, long amount) {}
    record ChainedEntry(UUID id, long sequence, String hashHex, Instant createdAt) {}

    void lockHead();
    List<ChainedEntry> append(List<NewEntry> entries);
    void advanceHead(ChainedEntry last);
}
