package io.github.oct8hacker.ledger.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Reads transfers back (FR-2.14, FR-4.7): by ID, the target of a transfer's Location, and by
 * {@code reference_id}, so a client whose Idempotency-Key has expired can check an outcome before retrying.
 * Both return the creation fields plus {@code reversal_id} once reversed, with {@code Cache-Control: no-store}.
 * There is no route that changes a transfer: Spring MVC answers PUT, PATCH and DELETE with 405 (FR-4.2).
 */
@RestController
class TransferReadController {
    private static final Pattern REFERENCE_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final TransferReads transfers;
    private final PostingResponseRenderer renderer;

    TransferReadController(TransferReads transfers, PostingResponseRenderer renderer) {
        this.transfers = transfers;
        this.renderer = renderer;
    }

    @Operation(summary = "Read one transfer", description = "Includes reversal_id once the transfer is reversed.",
            responses = {
                @ApiResponse(responseCode = "200", description = "The transfer.",
                        content = @Content(mediaType = PostingOpenApi.JSON,
                                schema = @Schema(implementation = PostingOpenApi.TransferDetails.class))),
                @ApiResponse(responseCode = "400", description = "Malformed transfer ID.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class))),
                @ApiResponse(responseCode = "404", description = "No transfer has this ID.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class)))
            })
    @GetMapping("/v1/transfers/{transferId}")
    ResponseEntity<byte[]> byId(@PathVariable String transferId) {
        if (!MoneyMovementBody.UUID_TEXT.matcher(transferId).matches()) {
            String detail = "The transferId path parameter must be a UUID.";
            throw MoneyMovementBody.problem(HttpStatus.BAD_REQUEST, "malformed-transfer-id",
                    "Malformed transfer ID", detail, List.of(Map.of("pointer", "/path/transferId", "detail", detail)));
        }
        return render(transfers.byId(UUID.fromString(transferId)).orElseThrow(TransferReadController::notFound));
    }

    @Operation(summary = "Look up a transfer by reference_id",
            description = "Use this to check an outcome before retrying once an Idempotency-Key may have expired. "
                    + "Only transfers are returned; a deposit reference is not found.",
            parameters = @Parameter(name = "reference_id", in = ParameterIn.QUERY, required = true,
                    schema = @Schema(type = "string", minLength = 1, maxLength = 64, pattern = "[A-Za-z0-9_-]+")),
            responses = {
                @ApiResponse(responseCode = "200", description = "The transfer with this reference_id.",
                        content = @Content(mediaType = PostingOpenApi.JSON,
                                schema = @Schema(implementation = PostingOpenApi.TransferDetails.class))),
                @ApiResponse(responseCode = "400", description = "Missing, repeated or malformed reference_id.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class))),
                @ApiResponse(responseCode = "404", description = "No transfer has this reference_id.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class)))
            })
    @GetMapping(TransferRequest.PATH)
    ResponseEntity<byte[]> byReference(HttpServletRequest request) {
        String[] values = request.getParameterValues("reference_id");
        if (values == null || values.length != 1 || !REFERENCE_ID.matcher(values[0]).matches()) {
            String detail = "Give exactly one reference_id of 1 to 64 letters, digits, underscores or hyphens.";
            throw MoneyMovementBody.problem(HttpStatus.BAD_REQUEST, "invalid-reference-id", "Invalid reference ID",
                    detail, List.of(Map.of("pointer", "/query/reference_id", "detail", detail)));
        }
        return render(transfers.byReference(values[0]).orElseThrow(TransferReadController::notFound));
    }

    private ResponseEntity<byte[]> render(TransferReads.Transfer transfer) {
        return StoredResponseHttpAdapter.toResponseEntity(renderer.transferRead(transfer.transaction(),
                transfer.sourceWalletId(), transfer.credit(), transfer.reversalId()));
    }

    private static ErrorResponseException notFound() {
        return PostingProblem.exception(PostingProblem.body(HttpStatus.NOT_FOUND, "transfer-not-found",
                "Transfer not found", "No transfer exists with that ID."));
    }
}
