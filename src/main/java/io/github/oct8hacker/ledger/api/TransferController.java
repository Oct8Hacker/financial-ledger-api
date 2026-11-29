package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.posting.PostingCommand;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TransferController {
    private final KeyedPostingHttp posting;

    TransferController(KeyedPostingHttp posting) {
        this.posting = posting;
    }

    @Operation(summary = "Transfer between wallets",
            description = PostingOpenApi.REFERENCE_REPLAY,
            parameters = @Parameter(name = IdempotencyKeyHeader.NAME, in = ParameterIn.HEADER, required = true,
                    description = PostingOpenApi.KEY, schema = @Schema(type = "string"), examples = {
                        @ExampleObject(name = "bare", value = PostingOpenApi.BARE_KEY),
                        @ExampleObject(name = "quoted", value = PostingOpenApi.QUOTED_KEY)
                    }),
            requestBody = @RequestBody(required = true, content = @Content(mediaType = PostingOpenApi.JSON,
                    schema = @Schema(implementation = PostingOpenApi.TransferInput.class))),
            responses = {
                @ApiResponse(responseCode = "200", description = "Reference replay. No Location header.",
                        content = @Content(mediaType = PostingOpenApi.JSON,
                                schema = @Schema(implementation = PostingOpenApi.TransferResponse.class))),
                @ApiResponse(responseCode = "201", description = "Transfer created, or replay of a stored 201.",
                        headers = @Header(name = "Location", description = "Relative transfer URI.",
                                schema = @Schema(type = "string", example = "/v1/transfers/{id}")),
                        content = @Content(mediaType = PostingOpenApi.JSON,
                                schema = @Schema(implementation = PostingOpenApi.TransferResponse.class))),
                @ApiResponse(responseCode = "400",
                        description = "Missing or malformed key, malformed ID, or invalid JSON or field type.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class))),
                @ApiResponse(responseCode = "404", description = "A wallet required for posting was not found.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class))),
                @ApiResponse(responseCode = "409", description = "A request with this key is still in progress.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class))),
                @ApiResponse(responseCode = "413", description = "Request body exceeds 16 KiB.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class))),
                @ApiResponse(responseCode = "415", description = "Content-Type must be application/json.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class))),
                @ApiResponse(responseCode = "422",
                        description = "Invalid fields, idempotency or reference conflict, or a posting rule rejection.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class))),
                @ApiResponse(responseCode = "500", description = "Unexpected posting failure.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class))),
                @ApiResponse(responseCode = "503",
                        description = "Claim unavailable, temporary posting failure, or unknown commit outcome.",
                        content = @Content(mediaType = PostingOpenApi.PROBLEM_JSON,
                                schema = @Schema(implementation = PostingOpenApi.ProblemResponse.class)))
            })
    @PostMapping(TransferRequest.PATH)
    public ResponseEntity<byte[]> transfer(HttpServletRequest request) throws IOException {
        TransferRequest transfer = TransferRequest.parse(request.getHeader(IdempotencyKeyHeader.NAME),
                request.getContentType(), request.getInputStream());
        return posting.execute(transfer.key(), transfer.fingerprint(),
                new PostingCommand.Transfer(transfer.sourceWalletId(), transfer.destinationWalletId(),
                        transfer.amount(), transfer.referenceId()));
    }
}
