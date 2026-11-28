package io.github.oct8hacker.ledger.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(PostingResponseRendererTest.ResponseController.class)
@Import({PostingResponseRenderer.class, PostingResponseRendererTest.ResponseController.class})
class PostingResponseRendererTest {
    private static final String PATH = "/test/reference-id-reused";
    @Autowired
    private PostingResponseRenderer renderer;

    @Autowired
    private JsonMapper json;

    @Autowired
    private MockMvc mvc;

    @Test
    void rendersTheStoredRejection() {
        StoredResponse response = renderer.referenceIdReused();
        JsonNode body = json.readTree(new String(response.body(), StandardCharsets.UTF_8));

        assertThat(response.status()).isEqualTo(422);
        assertThat(response.location()).isNull();
        assertThat(body.path("type").asText()).isEqualTo("/problems/reference-id-reused");
        assertThat(body.path("title").asText()).isEqualTo("Reference ID reused");
        assertThat(body.path("status").intValue()).isEqualTo(422);
        assertThat(body.path("detail").asText())
                .isEqualTo("This reference_id was already used with a different request payload.");
    }

    @Test
    void writesTheRenderedRejectionThroughTheHttpAdapter() throws Exception {
        byte[] storedBody = renderer.referenceIdReused().body();
        mvc.perform(get(PATH))
                .andExpect(status().is(422))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(content().bytes(storedBody))
                .andExpect(jsonPath("$.type").value("/problems/reference-id-reused"))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @RestController
    static class ResponseController {
        private final PostingResponseRenderer renderer;

        ResponseController(PostingResponseRenderer renderer) {
            this.renderer = renderer;
        }

        @GetMapping(PATH)
        ResponseEntity<byte[]> referenceIdReused() {
            return StoredResponseHttpAdapter.toResponseEntity(renderer.referenceIdReused());
        }
    }
}
