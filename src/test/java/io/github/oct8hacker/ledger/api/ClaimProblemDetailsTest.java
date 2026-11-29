package io.github.oct8hacker.ledger.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.oct8hacker.ledger.idempotency.ClaimResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(ClaimProblemDetailsTest.ClaimController.class)
@Import(ClaimProblemDetailsTest.ClaimController.class)
class ClaimProblemDetailsTest {
    @Autowired
    private MockMvc mvc;

    @Test
    void mapsInProgressToConflict() throws Exception {
        expectProblem("/test/claim/in-progress", 409, "/problems/idempotency-request-in-progress");
    }

    @Test
    void mapsPayloadMismatchToUnprocessableContent() throws Exception {
        expectProblem("/test/claim/payload-mismatch", 422, "/problems/idempotency-key-reused");
    }

    @Test
    void mapsUnavailableToServiceUnavailable() throws Exception {
        expectProblem("/test/claim/unavailable", 503, "/problems/idempotency-claim-unavailable")
                .andExpect(jsonPath("$.title").value("Idempotency claim unavailable"))
                .andExpect(jsonPath("$.detail").value(
                        "The idempotency claim could not be acquired. Retry later with the same Idempotency-Key."));
    }

    private ResultActions expectProblem(String path, int code, String type) throws Exception {
        return mvc.perform(post(path))
                .andExpect(status().is(code))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(code))
                .andExpect(jsonPath("$.type").value(type))
                .andExpect(jsonPath("$.title").isNotEmpty())
                .andExpect(jsonPath("$.detail").isNotEmpty())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(header().doesNotExist(HttpHeaders.RETRY_AFTER));
    }

    @RestController
    static class ClaimController {
        @PostMapping("/test/claim/in-progress")
        void inProgress() {
            throw ClaimProblemDetails.toException(new ClaimResult.InProgress());
        }

        @PostMapping("/test/claim/payload-mismatch")
        void payloadMismatch() {
            throw ClaimProblemDetails.toException(new ClaimResult.PayloadMismatch());
        }

        @PostMapping("/test/claim/unavailable")
        void unavailable() {
            throw ClaimProblemDetails.toException(new ClaimResult.Unavailable());
        }
    }
}
