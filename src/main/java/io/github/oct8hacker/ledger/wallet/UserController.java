package io.github.oct8hacker.ledger.wallet;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** {@code POST /v1/users} (FR-1.1). A user has no client-settable fields, so the body is empty or {@code {}}. */
@RestController
class UserController {

    private final WalletService wallets;

    UserController(WalletService wallets) {
        this.wallets = wallets;
    }

    @PostMapping("/v1/users")
    ResponseEntity<WalletResponses.User> create(
            @RequestHeader(value = HttpHeaders.CONTENT_TYPE, required = false) String contentType,
            @RequestBody(required = false) byte[] body) {
        JsonNode object = JsonBody.readObject(contentType, body);
        List<Map<String, String>> errors = new ArrayList<>();
        JsonBody.rejectUnknownFields(object, List.of(), errors);
        if (!errors.isEmpty()) {
            throw ApiProblems.problem(HttpStatus.UNPROCESSABLE_CONTENT, "invalid-request-fields",
                    "Invalid request fields", "A user has no fields the client can set.", errors);
        }
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(wallets.createUser());
    }
}
