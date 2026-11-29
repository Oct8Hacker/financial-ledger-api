package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.idempotency.ClaimResult;
import io.github.oct8hacker.ledger.idempotency.IdempotencyKey;
import io.github.oct8hacker.ledger.idempotency.RequestFingerprint;
import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import io.github.oct8hacker.ledger.posting.CommitOutcomeUnknownException;
import io.github.oct8hacker.ledger.posting.KeyedPosting;
import io.github.oct8hacker.ledger.posting.PostingCommand;
import io.github.oct8hacker.ledger.posting.PostingResult;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

@Component
class KeyedPostingHttp {
    private final KeyedPosting posting;

    KeyedPostingHttp(KeyedPosting posting) {
        this.posting = posting;
    }

    ResponseEntity<byte[]> execute(IdempotencyKey key, RequestFingerprint fingerprint, PostingCommand command) {
        PostingResult result;
        try {
            result = posting.execute(key, fingerprint, command);
        } catch (CommitOutcomeUnknownException ex) {
            throw PostingProblemDetails.commitOutcomeUnknown();
        } catch (RuntimeException ex) {
            throw PostingProblemDetails.temporaryFailure(ex) ? PostingProblemDetails.postingUnavailable()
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
}
