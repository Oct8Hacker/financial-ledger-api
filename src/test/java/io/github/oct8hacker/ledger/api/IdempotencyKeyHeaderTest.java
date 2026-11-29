package io.github.oct8hacker.ledger.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(IdempotencyKeyHeaderTest.ValidationController.class)
@Import(IdempotencyKeyHeaderTest.ValidationController.class)
class IdempotencyKeyHeaderTest {
    private static final String PATH = "/test/idempotency-key";

    @Autowired
    private MockMvc mvc;

    @Test
    void reportsMissingHeader() throws Exception {
        expectProblem(mvc.perform(post(PATH)), "/problems/idempotency-key-missing",
                "Missing Idempotency-Key", "The Idempotency-Key header is required.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "not-a-uuid", "1-1-1-1-1"})
    void reportsMalformedHeader(String value) throws Exception {
        expectProblem(mvc.perform(post(PATH).header(IdempotencyKeyHeader.NAME, value)),
                "/problems/idempotency-key-malformed", "Malformed Idempotency-Key",
                "The Idempotency-Key header must be a UUID.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"550e8400-e29b-41d4-a716-446655440000", "\"550E8400-E29B-41D4-A716-446655440000\""})
    void acceptsSupportedUuidForms(String value) throws Exception {
        mvc.perform(post(PATH).header(IdempotencyKeyHeader.NAME, value))
                .andExpect(status().isNoContent());
    }

    private static void expectProblem(ResultActions result, String type, String title, String detail)
            throws Exception {
        result.andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(type))
                .andExpect(jsonPath("$.title").value(title))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value(detail))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].pointer").value("/headers/Idempotency-Key"))
                .andExpect(jsonPath("$.errors[0].detail").value(detail));
    }

    @RestController
    static class ValidationController {
        @PostMapping(PATH)
        ResponseEntity<Void> validate(@RequestHeader(name = IdempotencyKeyHeader.NAME, required = false) String value) {
            IdempotencyKeyHeader.parse(value);
            return ResponseEntity.noContent().build();
        }
    }
}
