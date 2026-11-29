package io.github.oct8hacker.ledger.wallet;

import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * RFC 9457 problem details for the W2 endpoints (IF-10, IF-11): a {@code /problems/...} type, title,
 * status and detail, a stable {@code code} (the type with underscores, for example {@code wallet_exists},
 * FR-1.5), plus JSON Pointers for bad fields. Never includes SQL or internal details. Every problem also
 * carries {@code Cache-Control: no-store}, like the successful wallet and ledger responses (IF-12).
 * W7 has the same shape for money movements; the two can share one helper once both have landed.
 */
final class ApiProblems {

    private ApiProblems() {
    }

    static ErrorResponseException problem(HttpStatus status, String type, String title, String detail) {
        return problem(status, type, title, detail, List.of());
    }

    static ErrorResponseException problem(HttpStatus status, String type, String title, String detail,
            List<Map<String, String>> errors) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("/problems/" + type));
        problem.setTitle(title);
        problem.setProperty("code", type.replace('-', '_'));
        if (!errors.isEmpty()) {
            problem.setProperty("errors", errors);
        }
        ErrorResponseException error = new ErrorResponseException(status, problem, null);
        error.getHeaders().setCacheControl(CacheControl.noStore());
        return error;
    }

    static Map<String, String> field(String pointer, String detail) {
        return Map.of("pointer", pointer, "detail", detail);
    }

    static ErrorResponseException walletNotFound() {
        return problem(HttpStatus.NOT_FOUND, "wallet-not-found", "Wallet not found", "No wallet has this ID.");
    }

    static ErrorResponseException invalidWalletId() {
        String detail = "The walletId path parameter must be a UUID.";
        return problem(HttpStatus.BAD_REQUEST, "invalid-wallet-id", "Invalid wallet ID", detail,
                List.of(field("/path/walletId", detail)));
    }
}
