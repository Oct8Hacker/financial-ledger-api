package io.github.oct8hacker.ledger.api;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

/** Documentation models for the JSON written by the posting routes. */
final class PostingOpenApi {
    static final String JSON = "application/json";
    static final String PROBLEM_JSON = "application/problem+json";
    static final String KEY = "One required UUID, accepted bare or in double quotes. Use a fresh v4 UUID for each new "
            + "operation and the same key for retries. An identical retry replays the stored status, body bytes and "
            + "Location, if present. A key still in progress returns 409. Reusing a completed key with another "
            + "payload returns 422. Completed results become eligible for cleanup once more than 24 hours have "
            + "elapsed since the initial claim.";
    static final String BARE_KEY = "550e8400-e29b-41d4-a716-446655440000";
    // Springdoc parses JSON example text, so encode the quotes as part of the string value.
    static final String QUOTED_KEY = "\"\\\"" + BARE_KEY + "\\\"\"";
    static final String REFERENCE_REPLAY = "A new key with the same reference_id and validated payload returns "
            + "the original transaction with 200 and no Location. A different payload for that reference returns 422.";
    static final String UTC_MICROS = "UTC timestamp with exactly six fractional digits and a trailing Z.";
    static final String ADMIN_SCHEME = "adminKey";

    private PostingOpenApi() {}

    @Schema(requiredProperties = {"amount", "reference_id"},
            additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    record DepositInput(
            @Schema(minimum = "1", maximum = "100000000", description = "Amount in minor units.") int amount,
            @Schema(minLength = 1, maxLength = 64, pattern = "[A-Za-z0-9_-]+") String reference_id) {}

    @Schema(requiredProperties = {"source_wallet_id", "destination_wallet_id", "amount", "reference_id"},
            additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    record TransferInput(UUID source_wallet_id, UUID destination_wallet_id,
            @Schema(minimum = "1", maximum = "100000000", description = "Amount in minor units.") int amount,
            @Schema(minLength = 1, maxLength = 64, pattern = "[A-Za-z0-9_-]+") String reference_id) {}

    @Schema(requiredProperties = {"id", "type", "reference_id", "created_at", "currency", "amount", "wallet_id"})
    record DepositResponse(UUID id, @Schema(allowableValues = "deposit") String type,
            @Schema(minLength = 1, maxLength = 64, pattern = "[A-Za-z0-9_-]+") String reference_id,
            @Schema(format = "date-time", description = UTC_MICROS, example = "2026-11-29T04:23:05.123000Z")
            String created_at, @Schema(allowableValues = {"INR", "USD"}) String currency,
            @Schema(minimum = "1", description = "Amount in minor units.") long amount, UUID wallet_id) {}

    @Schema(requiredProperties = {"id", "type", "reference_id", "created_at", "currency", "amount",
        "source_wallet_id", "destination_wallet_id"})
    record TransferResponse(UUID id, @Schema(allowableValues = "transfer") String type,
            @Schema(minLength = 1, maxLength = 64, pattern = "[A-Za-z0-9_-]+") String reference_id,
            @Schema(format = "date-time", description = UTC_MICROS, example = "2026-11-29T04:23:05.123000Z")
            String created_at, @Schema(allowableValues = {"INR", "USD"}) String currency,
            @Schema(minimum = "1", description = "Amount in minor units.") long amount,
            UUID source_wallet_id, UUID destination_wallet_id) {}

    @Schema(description = "A transfer read back. reversal_id appears only once the transfer is reversed.",
            requiredProperties = {"id", "type", "reference_id", "created_at", "currency", "amount",
                "source_wallet_id", "destination_wallet_id"})
    record TransferDetails(UUID id, @Schema(allowableValues = "transfer") String type,
            @Schema(minLength = 1, maxLength = 64, pattern = "[A-Za-z0-9_-]+") String reference_id,
            @Schema(format = "date-time", description = UTC_MICROS, example = "2026-11-29T04:23:05.123000Z")
            String created_at, @Schema(allowableValues = {"INR", "USD"}) String currency,
            @Schema(minimum = "1", description = "Amount in minor units.") long amount,
            UUID source_wallet_id, UUID destination_wallet_id,
            @Schema(description = "The reversal transaction's ID (FR-4.7).") UUID reversal_id) {}

    @Schema(description = "Provisional reversal success response.",
            requiredProperties = {"id", "type", "original_transfer_id", "created_at", "currency", "amount"})
    record ReversalResponse(UUID id, @Schema(allowableValues = "reversal") String type, UUID original_transfer_id,
            @Schema(format = "date-time", description = UTC_MICROS, example = "2026-11-29T04:23:05.123000Z")
            String created_at, @Schema(allowableValues = {"INR", "USD"}) String currency,
            @Schema(minimum = "1", description = "Amount in minor units.") long amount) {}

    @Schema(requiredProperties = {"type", "title", "status", "detail", "code"})
    record ProblemResponse(String type, String title, int status, String detail, String instance,
            List<FieldError> errors, String code) {}

    record FieldError(String pointer, String detail) {}
}
