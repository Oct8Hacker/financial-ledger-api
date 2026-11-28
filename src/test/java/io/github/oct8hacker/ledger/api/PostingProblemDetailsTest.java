package io.github.oct8hacker.ledger.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(PostingProblemDetailsTest.PostingController.class)
@Import(PostingProblemDetailsTest.PostingController.class)
class PostingProblemDetailsTest {
    @Autowired
    private MockMvc mvc;

    @ParameterizedTest
    @CsvSource({
        "503, posting-unavailable, Posting unavailable, "
                + "The posting could not be completed. Retry later with the same Idempotency-Key.",
        "503, posting-outcome-unknown, Posting outcome unknown, "
                + "The posting may have completed. Retry with the same Idempotency-Key to recover the result.",
        "500, posting-failed, Posting failed, The posting could not be completed."
    })
    void returnsPostingProblem(int code, String type, String title, String detail) throws Exception {
        mvc.perform(post("/test/{failure}", type))
                .andExpect(status().is(code))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(code))
                .andExpect(jsonPath("$.type").value("/problems/" + type))
                .andExpect(jsonPath("$.title").value(title))
                .andExpect(jsonPath("$.detail").value(detail))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(header().doesNotExist(HttpHeaders.RETRY_AFTER));
    }

    @RestController
    static class PostingController {
        @PostMapping("/test/posting-unavailable")
        void postingUnavailable() {
            throw PostingProblemDetails.postingUnavailable();
        }

        @PostMapping("/test/posting-outcome-unknown")
        void commitOutcomeUnknown() {
            throw PostingProblemDetails.commitOutcomeUnknown();
        }

        @PostMapping("/test/posting-failed")
        void postingFailed() {
            throw PostingProblemDetails.postingFailed();
        }
    }
}
