package io.github.oct8hacker.ledger.wallet;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * W2 wallet endpoints (FR-1.2 to FR-1.5, FR-1.12, IF-4 to IF-8, IF-12):
 * {@code POST /v1/wallets}, {@code GET /v1/wallets/{walletId}} and {@code GET /v1/wallets/{walletId}/transactions}.
 * Every response sends {@code Cache-Control: no-store}.
 */
@RestController
class WalletController {

    static final Set<String> CURRENCIES = Set.of("INR", "USD");
    private static final int DEFAULT_LIMIT = 50;
    private static final int MAX_LIMIT = 100;
    private static final Pattern LIMIT = Pattern.compile("[1-9][0-9]{0,2}");

    private final WalletService wallets;
    private final WalletRepository repository;

    WalletController(WalletService wallets, WalletRepository repository) {
        this.wallets = wallets;
        this.repository = repository;
    }

    @PostMapping("/v1/wallets")
    ResponseEntity<WalletResponses.Wallet> create(
            @RequestHeader(value = HttpHeaders.CONTENT_TYPE, required = false) String contentType,
            @RequestBody(required = false) byte[] body) {
        JsonNode object = JsonBody.readObject(contentType, body);
        List<Map<String, String>> errors = new ArrayList<>();
        UUID userId = userId(object, errors);
        String currency = currency(object, errors);
        JsonBody.rejectUnknownFields(object, List.of("user_id", "currency"), errors);
        if (!errors.isEmpty()) {
            boolean onlyCurrency = errors.size() == 1 && "/currency".equals(errors.getFirst().get("pointer"))
                    && object.has("currency");
            throw onlyCurrency
                    ? ApiProblems.problem(HttpStatus.UNPROCESSABLE_CONTENT, "unsupported-currency",
                            "Unsupported currency", "Wallets can be created in INR or USD.", errors)
                    : ApiProblems.problem(HttpStatus.UNPROCESSABLE_CONTENT, "invalid-request-fields",
                            "Invalid request fields", "One or more wallet fields are invalid.", errors);
        }
        WalletService.Created created;
        try {
            created = wallets.createWallet(userId, currency);
        } catch (DuplicateKeyException race) {
            created = new WalletService.Created.AlreadyExists();
        } catch (DataIntegrityViolationException race) {
            created = new WalletService.Created.UserNotFound();
        }
        return switch (created) {
            case WalletService.Created.Wallet wallet -> ResponseEntity
                    .created(URI.create("/v1/wallets/" + wallet.wallet().id()))
                    .cacheControl(CacheControl.noStore())
                    .body(WalletResponses.Wallet.of(wallet.wallet()));
            case WalletService.Created.UserNotFound notFound -> throw ApiProblems.problem(HttpStatus.NOT_FOUND,
                    "user-not-found", "User not found", "No user has this ID.");
            case WalletService.Created.AlreadyExists exists -> throw ApiProblems.problem(
                    HttpStatus.UNPROCESSABLE_CONTENT, "wallet-exists", "Wallet exists",
                    "This user already has a wallet in this currency.");
        };
    }

    @GetMapping("/v1/wallets/{walletId}")
    ResponseEntity<WalletResponses.Wallet> get(@PathVariable String walletId) {
        WalletRepository.WalletRow wallet = repository.findWallet(walletId(walletId))
                .orElseThrow(ApiProblems::walletNotFound);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(WalletResponses.Wallet.of(wallet));
    }

    @GetMapping("/v1/wallets/{walletId}/transactions")
    ResponseEntity<WalletResponses.EntryPage> entries(@PathVariable String walletId,
            @RequestParam(required = false) String limit, @RequestParam(required = false) String cursor) {
        UUID id = walletId(walletId);
        int pageSize = limit(limit);
        long before = EntryCursor.decode(cursor);
        if (repository.findWallet(id).isEmpty()) {
            throw ApiProblems.walletNotFound();
        }
        // One extra row tells whether another page exists.
        List<WalletRepository.EntryRow> rows = repository.entries(id, before, pageSize + 1);
        boolean more = rows.size() > pageSize;
        List<WalletRepository.EntryRow> page = more ? rows.subList(0, pageSize) : rows;
        String next = more ? EntryCursor.encode(page.getLast().sequence()) : null;
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new WalletResponses.EntryPage(page.stream().map(WalletResponses.Entry::of).toList(), next));
    }

    /** IF-6: a malformed ID is 400 before any lookup. */
    private static UUID walletId(String text) {
        if (!JsonBody.UUID_TEXT.matcher(text).matches()) {
            throw ApiProblems.invalidWalletId();
        }
        return UUID.fromString(text);
    }

    private static int limit(String text) {
        if (text == null) {
            return DEFAULT_LIMIT;
        }
        if (!LIMIT.matcher(text).matches() || Integer.parseInt(text) > MAX_LIMIT) {
            String detail = "The limit must be an integer from 1 to " + MAX_LIMIT + ".";
            throw ApiProblems.problem(HttpStatus.BAD_REQUEST, "invalid-limit", "Invalid limit", detail,
                    List.of(ApiProblems.field("/query/limit", detail)));
        }
        return Integer.parseInt(text);
    }

    private static UUID userId(JsonNode object, List<Map<String, String>> errors) {
        JsonNode node = object.path("user_id");
        if (node.isMissingNode()) {
            errors.add(ApiProblems.field("/user_id", "User ID is required."));
            return null;
        }
        if (!node.isString()) {
            throw JsonBody.wrongType("user_id", "a string");
        }
        if (!JsonBody.UUID_TEXT.matcher(node.asString()).matches()) {
            String detail = "User ID must be a UUID.";
            throw invalid("invalid-user-id", "Invalid user ID", detail, "/user_id");
        }
        return UUID.fromString(node.asString());
    }

    private static String currency(JsonNode object, List<Map<String, String>> errors) {
        JsonNode node = object.path("currency");
        if (node.isMissingNode()) {
            errors.add(ApiProblems.field("/currency", "Currency is required."));
            return null;
        }
        if (!node.isString()) {
            throw JsonBody.wrongType("currency", "a string");
        }
        if (!CURRENCIES.contains(node.asString())) {
            errors.add(ApiProblems.field("/currency", "Currency must be INR or USD."));
        }
        return node.asString();
    }

    private static ErrorResponseException invalid(String type, String title, String detail, String pointer) {
        return ApiProblems.problem(HttpStatus.BAD_REQUEST, type, title, detail,
                List.of(ApiProblems.field(pointer, detail)));
    }
}
