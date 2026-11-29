package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import io.github.oct8hacker.ledger.posting.AttemptTracker;
import io.github.oct8hacker.ledger.posting.PostingService;
import io.github.oct8hacker.ledger.posting.ReversalCommand;
import io.github.oct8hacker.ledger.security.AdminKey;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReversalController {
    private final AdminKey adminKey;
    private final PostingService posting;

    ReversalController(AdminKey adminKey, PostingService posting) {
        this.adminKey = adminKey;
        this.posting = posting;
    }

    @PostMapping("/v1/transfers/{transferId}/reversals")
    public ResponseEntity<?> reverse(@PathVariable String transferId, @RequestHeader HttpHeaders headers) {
        if (!adminKey.accepts(headers.get(AdminKey.HEADER))) {
            var error = MoneyMovementBody.problem(HttpStatus.UNAUTHORIZED, "admin-key-required", "Admin key required",
                    "Supply a valid admin key in the X-Admin-Key header.", List.of());
            return ResponseEntity.status(error.getStatusCode())
                    .header(HttpHeaders.WWW_AUTHENTICATE, "ApiKey realm=\"ledger\"")
                    .cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(error.getBody());
        }
        if (!MoneyMovementBody.UUID_TEXT.matcher(transferId).matches()) {
            String detail = "The transferId path parameter must be a UUID.";
            throw MoneyMovementBody.problem(HttpStatus.BAD_REQUEST, "malformed-transfer-id", "Malformed transfer ID",
                    detail, List.of(Map.of("pointer", "/path/transferId", "detail", detail)));
        }

        var attempt = new AttemptTracker();
        StoredResponse result;
        try {
            result = posting.reverse(new ReversalCommand(UUID.fromString(transferId)), attempt);
        } catch (RuntimeException ex) {
            if (attempt.commitOutcomeUnknown(ex)) {
                throw PostingProblemDetails.reversalOutcomeUnknown();
            }
            throw PostingProblemDetails.temporaryFailure(ex) ? PostingProblemDetails.reversalUnavailable()
                    : PostingProblemDetails.postingFailed();
        }
        var response = StoredResponseHttpAdapter.toResponseEntity(result);
        return ResponseEntity.status(response.getStatusCode()).headers(response.getHeaders())
                .cacheControl(CacheControl.noStore()).body(response.getBody());
    }
}
