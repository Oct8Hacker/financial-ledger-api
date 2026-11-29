package io.github.oct8hacker.ledger.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.oct8hacker.ledger.idempotency.ClaimBudget;
import io.github.oct8hacker.ledger.idempotency.ClaimResult;
import io.github.oct8hacker.ledger.idempotency.IdempotencyCompletion;
import io.github.oct8hacker.ledger.idempotency.IdempotencyKey;
import io.github.oct8hacker.ledger.idempotency.IdempotencyService;
import io.github.oct8hacker.ledger.idempotency.RequestFingerprint;
import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest
@ActiveProfiles("test")
class PostingResponseReplayIntegrationTest {
    @Autowired
    private IdempotencyService claims;
    @Autowired
    private IdempotencyCompletion completion;
    @Autowired
    private PostingResponseRenderer renderer;
    @Autowired
    private PlatformTransactionManager manager;
    @Autowired
    private JdbcTemplate db;

    private final IdempotencyKey key = IdempotencyKey.parse(UUID.randomUUID().toString());

    @AfterEach
    void deleteClaim() {
        db.update("DELETE FROM idempotency_keys WHERE key_hash = ?", key.hash());
    }

    @Test
    void replaysStoredCurrencyMismatchOverHttp() throws Exception {
        var fingerprint = RequestFingerprint.fromValidatedRequest("POST", "/v1/transfers", Map.of("amount", 100L));
        var initial = claims.claim(key, fingerprint, new ClaimBudget());
        assertThat(initial).isInstanceOf(ClaimResult.Claimed.class);
        var claim = ((ClaimResult.Claimed) initial).claim();
        var original = new TransactionTemplate(manager).execute(transaction -> {
            var response = renderer.currencyMismatch();
            completion.complete(claim, response);
            return response;
        });

        var result = claims.claim(key, fingerprint, new ClaimBudget());
        assertThat(result).isInstanceOf(ClaimResult.Replay.class);
        var replay = ((ClaimResult.Replay) result).response();

        MockMvcBuilders.standaloneSetup(new ReplayController(replay)).build()
                .perform(get("/test/replay"))
                .andExpect(status().is(422))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(content().bytes(original.body()))
                .andExpect(jsonPath("$.code").value("currency_mismatch"));
    }

    @RestController
    @TestComponent
    private record ReplayController(StoredResponse response) {
        @GetMapping("/test/replay")
        ResponseEntity<byte[]> replay() {
            return StoredResponseHttpAdapter.toResponseEntity(response);
        }
    }
}
