package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import io.github.oct8hacker.ledger.posting.AttemptTracker;
import io.github.oct8hacker.ledger.posting.PostingService;
import io.github.oct8hacker.ledger.posting.ReversalCommand;
import io.github.oct8hacker.ledger.security.AdminKey;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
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

@SecurityScheme(name = PostingOpenApi.ADMIN_SCHEME, type = SecuritySchemeType.APIKEY,
        in = SecuritySchemeIn.HEADER, paramName = AdminKey.HEADER)
@RestController
public class ReversalController {
    private final AdminKey adminKey;
    private final PostingService posting;

    ReversalController(AdminKey adminKey, PostingService posting) {
        this.adminKey = adminKey;
        this.posting = posting;
    }

    @Operation(summary = "Reverse a transfer in full",
            description = "Admin only. Creates a linked reversal without an idempotency claim.",
            security = @SecurityRequirement(name = PostingOpenApi.ADMIN_SCHEME), responses = {
                @ApiResponse(responseCode = "201",
                        description = "Reversal created. Provisional response schema. No Location header.",
                        content = @Content(mediaType = PostingOpenApi.JSON,
                                schema = @Schema(implementation = PostingOpenApi.ReversalResponse.class))),
                @ApiResponse(responseCode = "400", description = "Malformed transfer ID.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class))),
                @ApiResponse(responseCode = "401", description = "Missing or invalid admin key.",
                        headers = @Header(name = "WWW-Authenticate", description = "Admin key challenge."),
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class))),
                @ApiResponse(responseCode = "404", description = "Original transaction not found.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class))),
                @ApiResponse(responseCode = "422",
                        description = "Already reversed, not reversible, or insufficient funds.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class))),
                @ApiResponse(responseCode = "500", description = "Unexpected posting failure.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class))),
                @ApiResponse(responseCode = "503",
                        description = "Temporary reversal failure or unknown commit outcome.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class)))
            })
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
