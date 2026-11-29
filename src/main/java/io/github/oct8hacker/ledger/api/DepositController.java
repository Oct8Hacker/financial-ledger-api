package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.posting.PostingCommand;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class DepositController {
    private final KeyedPostingHttp posting;

    DepositController(KeyedPostingHttp posting) {
        this.posting = posting;
    }

    @PostMapping("/v1/wallets/{walletId}/deposits")
    public ResponseEntity<byte[]> deposit(@PathVariable String walletId, HttpServletRequest request)
            throws IOException {
        DepositRequest deposit = DepositRequest.parse(walletId, request.getHeader(IdempotencyKeyHeader.NAME),
                request.getContentType(), request.getInputStream());
        return posting.execute(deposit.key(), deposit.fingerprint(),
                new PostingCommand.Deposit(deposit.walletId(), deposit.amount(), deposit.referenceId()));
    }
}
