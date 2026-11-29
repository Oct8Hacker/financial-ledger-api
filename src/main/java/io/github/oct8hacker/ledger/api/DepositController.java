package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.idempotency.ClaimResult;
import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import io.github.oct8hacker.ledger.posting.CommitOutcomeUnknownException;
import io.github.oct8hacker.ledger.posting.KeyedPosting;
import io.github.oct8hacker.ledger.posting.PostingCommand;
import io.github.oct8hacker.ledger.posting.PostingResult;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.Set;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class DepositController {
    private static final Set<String> TEMPORARY_SQL_STATES = Set.of("40P01", "40001", "55P03", "57014");

    private final KeyedPosting posting;

    public DepositController(KeyedPosting posting) {
        this.posting = posting;
    }

    @PostMapping("/v1/wallets/{walletId}/deposits")
    public ResponseEntity<byte[]> deposit(@PathVariable String walletId, HttpServletRequest request)
            throws IOException {
        DepositRequest deposit = DepositRequest.parse(walletId, request.getHeader(IdempotencyKeyHeader.NAME),
                request.getContentType(), request.getInputStream());
        PostingResult result;
        try {
            result = posting.execute(deposit.key(), deposit.fingerprint(),
                    new PostingCommand.Deposit(deposit.walletId(), deposit.amount(), deposit.referenceId()));
        } catch (CommitOutcomeUnknownException ex) {
            throw PostingProblemDetails.commitOutcomeUnknown();
        } catch (RuntimeException ex) {
            throw temporaryFailure(ex) ? PostingProblemDetails.postingUnavailable()
                    : PostingProblemDetails.postingFailed();
        }

        StoredResponse response = switch (result) {
            case PostingResult.Responded posted -> posted.response();
            case PostingResult.NotClaimed notClaimed -> switch (notClaimed.result()) {
                case ClaimResult.Replay replay -> replay.response();
                case ClaimResult.InProgress conflict -> throw ClaimProblemDetails.toException(conflict);
                case ClaimResult.PayloadMismatch mismatch -> throw ClaimProblemDetails.toException(mismatch);
                case ClaimResult.Unavailable unavailable -> throw ClaimProblemDetails.toException(unavailable);
                case ClaimResult.Claimed ignored -> throw new IllegalStateException("Unexpected claim");
            };
        };
        return StoredResponseHttpAdapter.toResponseEntity(response);
    }

    private static boolean temporaryFailure(Throwable error) {
        boolean openingTransaction = false;
        for (Throwable cause = error; cause != null && cause != cause.getCause(); cause = cause.getCause()) {
            if (cause instanceof CannotCreateTransactionException) {
                openingTransaction = true;
            }
            if (openingTransaction && cause instanceof SQLTransientConnectionException) {
                return true;
            }
            if (cause instanceof SQLException sql && sql.getSQLState() != null
                    && TEMPORARY_SQL_STATES.contains(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }
}
