package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.api.PostingResponseRenderer.CreditEntry;
import io.github.oct8hacker.ledger.api.PostingResponseRenderer.Success;
import io.github.oct8hacker.ledger.api.PostingResponseRenderer.TransactionValues;
import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import io.github.oct8hacker.ledger.posting.PostingOutcome;
import io.github.oct8hacker.ledger.posting.PostingOutcome.TransactionView;
import io.github.oct8hacker.ledger.posting.ResponseRenderer;
import org.springframework.stereotype.Component;

/** Connects W3's posting outcomes to the W7 response renderers. */
@Component
class PostingOutcomeRenderer implements ResponseRenderer {
    private final PostingResponseRenderer renderer;

    PostingOutcomeRenderer(PostingResponseRenderer renderer) {
        this.renderer = renderer;
    }

    @Override
    public StoredResponse render(PostingOutcome outcome) {
        return switch (outcome) {
            case PostingOutcome.Posted posted -> success(Success.CREATED, posted.transaction());
            case PostingOutcome.ReferenceReplay replay -> success(Success.REFERENCE_REPLAY, replay.original());
            case PostingOutcome.BusinessRejection rejection -> switch (rejection.reason()) {
                case WALLET_NOT_FOUND -> renderer.walletNotFound();
                case FUNDING_ACCOUNT_NOT_FOUND -> renderer.postingAccountNotFound();
                case TRANSFER_NOT_FOUND -> renderer.transferNotFound();
                case INSUFFICIENT_FUNDS -> renderer.insufficientFunds();
                case CURRENCY_MISMATCH -> renderer.currencyMismatch();
                case SAME_WALLET -> renderer.sameWallet();
                case REFERENCE_ID_REUSED -> renderer.referenceIdReused();
                case NOT_REVERSIBLE -> renderer.transactionNotReversible();
                case ALREADY_REVERSED -> renderer.transferAlreadyReversed();
            };
        };
    }

    private StoredResponse success(Success success, TransactionView transaction) {
        var values = new TransactionValues(transaction.id(), transaction.referenceId(), transaction.createdAt(),
                transaction.currency());
        var credit = new CreditEntry(transaction.creditAccountId(), transaction.amount());
        return switch (transaction.type()) {
            case "deposit" -> renderer.deposit(success, values, credit);
            case "transfer" -> renderer.transfer(success, values, transaction.debitAccountId(), credit);
            case "reversal" -> renderer.reversal(values, transaction.originalTransferId(), transaction.amount());
            default -> throw new IllegalArgumentException("Unsupported posting type");
        };
    }
}
