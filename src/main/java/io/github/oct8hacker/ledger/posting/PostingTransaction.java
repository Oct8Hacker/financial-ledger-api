package io.github.oct8hacker.ledger.posting;

import io.github.oct8hacker.ledger.chain.LedgerChain;
import io.github.oct8hacker.ledger.chain.LedgerChain.ChainedEntry;
import io.github.oct8hacker.ledger.chain.LedgerChain.NewEntry;
import io.github.oct8hacker.ledger.idempotency.Claim;
import io.github.oct8hacker.ledger.idempotency.ExistingTransaction;
import io.github.oct8hacker.ledger.idempotency.IdempotencyCompletion;
import io.github.oct8hacker.ledger.idempotency.ReferenceIndex;
import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import io.github.oct8hacker.ledger.posting.PostingOutcome.BusinessRejection;
import io.github.oct8hacker.ledger.posting.PostingOutcome.Posted;
import io.github.oct8hacker.ledger.posting.PostingOutcome.ReferenceReplay;
import io.github.oct8hacker.ledger.posting.PostingOutcome.Rejection;
import io.github.oct8hacker.ledger.posting.PostingOutcome.TransactionView;
import io.github.oct8hacker.ledger.posting.PostingRepository.LockedAccount;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The inner posting bean: one Read Committed transaction per attempt (ADR-001, ADR-002 §1 and §3). The outer
 * {@link PostingService} retries it; this bean never retries and never catches database errors.
 *
 * <p>Steps, in the order of the posting-service interface §2: timeouts; lock the accounts in ascending ID
 * order (a missing account is a stored 404); lock the chain head; look up the reference_id (same fingerprint:
 * 200 replay, different: 422); business rules (422); insert the transaction; append debit then credit;
 * update both balances relative to the stored value; advance the head; render the response; complete the
 * key under its owner-token guard as the last write.
 */
@Service
class PostingTransaction {

    private final PostingRepository repository;
    private final LedgerChain chain;
    private final ReferenceIndex references;
    private final IdempotencyCompletion completion;
    private final ObjectProvider<ResponseRenderer> renderer;
    private final PostingHooks hooks;
    private final Clock clock;

    PostingTransaction(PostingRepository repository, LedgerChain chain, ReferenceIndex references,
            IdempotencyCompletion completion, ObjectProvider<ResponseRenderer> renderer, PostingHooks hooks,
            Clock clock) {
        this.repository = repository;
        this.chain = chain;
        this.references = references;
        this.completion = completion;
        this.renderer = renderer;
        this.hooks = hooks;
        this.clock = clock;
    }

    /** A keyed deposit or transfer. Business rejections and reference replays commit too (FR-2.10, FR-2.12). */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StoredResponse post(PostingCommand command, Claim claim, AttemptTracker attempt) {
        attempt.started();
        hooks.attemptStarted();
        repository.setTimeouts();
        PostingOutcome outcome = switch (command) {
            case PostingCommand.Deposit deposit -> deposit(deposit, claim.fp().hash());
            case PostingCommand.Transfer transfer -> transfer(transfer, claim.fp().hash());
        };
        StoredResponse response = renderer.getObject().render(outcome);
        completion.complete(claim, response);
        attempt.bodyFinished();
        return response;
    }

    /** An admin reversal: same locks and chain calls, no key, no completion (posting-service interface §2). */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StoredResponse reverse(ReversalCommand command, AttemptTracker attempt) {
        attempt.started();
        hooks.attemptStarted();
        repository.setTimeouts();
        StoredResponse response = renderer.getObject().render(reversal(command.transferId()));
        attempt.bodyFinished();
        return response;
    }

    private PostingOutcome deposit(PostingCommand.Deposit deposit, byte[] fingerprint) {
        Optional<String> currency = repository.walletCurrency(deposit.walletId());
        if (currency.isEmpty()) {
            return new BusinessRejection(Rejection.WALLET_NOT_FOUND);
        }
        // A missing funding account is a stored 404 like a missing wallet (ADR-003 §4 step 5).
        Optional<UUID> fundingId = repository.fundingAccount(currency.get());
        if (fundingId.isEmpty()) {
            return new BusinessRejection(Rejection.FUNDING_ACCOUNT_NOT_FOUND);
        }
        UUID funding = fundingId.get();
        Map<UUID, LockedAccount> locked = repository.lockAccounts(accounts(funding, deposit.walletId()));
        if (!isWallet(locked.get(deposit.walletId()))) {
            return new BusinessRejection(Rejection.WALLET_NOT_FOUND);
        }
        LockedAccount fundingRow = locked.get(funding);
        if (fundingRow == null || !"funding".equals(fundingRow.type())
                || !fundingRow.currency().equals(currency.get())) {
            return new BusinessRejection(Rejection.FUNDING_ACCOUNT_NOT_FOUND);
        }
        lockHead();
        Optional<PostingOutcome> existing = existingReference(deposit.referenceId(), fingerprint);
        if (existing.isPresent()) {
            return existing.get();
        }
        return new Posted(write("deposit", currency.get(), deposit.referenceId(), fingerprint, null, funding,
                deposit.walletId(), deposit.amount()));
    }

    private PostingOutcome transfer(PostingCommand.Transfer transfer, byte[] fingerprint) {
        UUID source = transfer.sourceWalletId();
        UUID destination = transfer.destinationWalletId();
        Map<UUID, LockedAccount> locked = repository.lockAccounts(accounts(source, destination));
        LockedAccount from = locked.get(source);
        LockedAccount to = locked.get(destination);
        if (!isWallet(from) || !isWallet(to)) {
            return new BusinessRejection(Rejection.WALLET_NOT_FOUND);
        }
        lockHead();
        Optional<PostingOutcome> existing = existingReference(transfer.referenceId(), fingerprint);
        if (existing.isPresent()) {
            return existing.get();
        }
        if (source.equals(destination)) {
            return new BusinessRejection(Rejection.SAME_WALLET);
        }
        if (!from.currency().equals(to.currency())) {
            return new BusinessRejection(Rejection.CURRENCY_MISMATCH);
        }
        if (from.balance() < transfer.amount()) {
            return new BusinessRejection(Rejection.INSUFFICIENT_FUNDS);
        }
        return new Posted(write("transfer", from.currency(), transfer.referenceId(), fingerprint, null, source,
                destination, transfer.amount()));
    }

    private PostingOutcome reversal(UUID transferId) {
        // Plain read of an immutable row, only to learn which accounts to lock (FR-4.1, FR-4.2).
        Optional<TransactionView> original = repository.view(transferId);
        if (original.isEmpty()) {
            return new BusinessRejection(Rejection.TRANSFER_NOT_FOUND);
        }
        TransactionView transfer = original.get();
        Map<UUID, LockedAccount> locked = repository.lockAccounts(
                accounts(transfer.debitAccountId(), transfer.creditAccountId()));
        lockHead();
        // After the head lock, so a concurrent reversal of the same transfer has committed or not started.
        if (!"transfer".equals(transfer.type())) {
            return new BusinessRejection(Rejection.NOT_REVERSIBLE);
        }
        if (repository.isReversed(transferId)) {
            return new BusinessRejection(Rejection.ALREADY_REVERSED);
        }
        if (locked.get(transfer.creditAccountId()).balance() < transfer.amount()) {
            return new BusinessRejection(Rejection.INSUFFICIENT_FUNDS);
        }
        return new Posted(write("reversal", transfer.currency(), null, null, transferId,
                transfer.creditAccountId(), transfer.debitAccountId(), transfer.amount()));
    }

    private void lockHead() {
        chain.lockHead();
        hooks.afterHeadLock();
    }

    /** Step 3: an existing reference ends the posting before any business rule (ADR-002 §3, FR-2.12). */
    private Optional<PostingOutcome> existingReference(String referenceId, byte[] fingerprint) {
        Optional<ExistingTransaction> existing = references.find(referenceId);
        if (existing.isEmpty()) {
            return Optional.empty();
        }
        if (!Arrays.equals(existing.get().requestFingerprint(), fingerprint)) {
            return Optional.of(new BusinessRejection(Rejection.REFERENCE_ID_REUSED));
        }
        return Optional.of(new ReferenceReplay(repository.view(existing.get().id()).orElseThrow()));
    }

    /** Steps 5 to 7: the transaction row, the chained debit and credit, both balances, then the head. */
    private TransactionView write(String type, String currency, String referenceId, byte[] fingerprint,
            UUID originalTransferId, UUID debitAccount, UUID creditAccount, long amount) {
        UUID transactionId = UUID.randomUUID();
        Instant createdAt = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        repository.insertTransaction(transactionId, type, currency, referenceId, fingerprint, originalTransferId,
                createdAt);
        List<ChainedEntry> entries = chain.append(List.of(
                new NewEntry(UUID.randomUUID(), transactionId, debitAccount, "D", amount),
                new NewEntry(UUID.randomUUID(), transactionId, creditAccount, "C", amount)));
        // Stored balances are credits minus debits (LD-3, LD-8).
        repository.addToBalance(debitAccount, -amount);
        repository.addToBalance(creditAccount, amount);
        hooks.afterBalanceUpdate();
        chain.advanceHead(entries.getLast());
        return repository.view(transactionId).orElseThrow();
    }

    /** The distinct accounts to lock; a transfer to the same wallet locks one row. */
    private static Set<UUID> accounts(UUID first, UUID second) {
        Set<UUID> ids = new LinkedHashSet<>();
        ids.add(first);
        ids.add(second);
        return ids;
    }

    private static boolean isWallet(LockedAccount account) {
        return account != null && "wallet".equals(account.type());
    }
}
