package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.posting.PostingCommand;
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

    @PostMapping(TransferRequest.PATH)
    public ResponseEntity<byte[]> transfer(HttpServletRequest request) throws IOException {
        TransferRequest transfer = TransferRequest.parse(request.getHeader(IdempotencyKeyHeader.NAME),
                request.getContentType(), request.getInputStream());
        return posting.execute(transfer.key(), transfer.fingerprint(),
                new PostingCommand.Transfer(transfer.sourceWalletId(), transfer.destinationWalletId(),
                        transfer.amount(), transfer.referenceId()));
    }
}
