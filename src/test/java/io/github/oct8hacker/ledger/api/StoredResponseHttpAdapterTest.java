package io.github.oct8hacker.ledger.api;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(StoredResponseHttpAdapterTest.ResponseController.class)
@Import(StoredResponseHttpAdapterTest.ResponseController.class)
class StoredResponseHttpAdapterTest {
    private static final String PATH = "/test/stored-response";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private StoredResponseSource source;

    @ParameterizedTest
    @MethodSource("storedResponses")
    void writesStoredResponse(int code, String json, String location, MediaType contentType) throws Exception {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        when(source.response()).thenReturn(new StoredResponse(code, body, location));

        ResultMatcher expectedLocation = location == null
                ? header().doesNotExist(HttpHeaders.LOCATION)
                : header().string(HttpHeaders.LOCATION, location);
        mvc.perform(get(PATH))
                .andExpect(status().is(code))
                .andExpect(content().contentType(contentType))
                .andExpect(content().bytes(body))
                .andExpect(expectedLocation);
    }

    static Stream<Arguments> storedResponses() {
        return Stream.of(
                Arguments.of(201, "{ \"label\" : \"Café 東京\" }\n", "/v1/transfers/a?label=caf%C3%A9",
                        MediaType.APPLICATION_JSON),
                Arguments.of(201, "{ \"label\" : \"Dépôt\" }\n", null, MediaType.APPLICATION_JSON),
                Arguments.of(200, "{ \"label\" : \"Référence\" }\n", null, MediaType.APPLICATION_JSON),
                Arguments.of(422, "{ \"detail\" : \"Solde insuffisant — ₹\" }\n", null,
                        MediaType.APPLICATION_PROBLEM_JSON));
    }

    interface StoredResponseSource {
        StoredResponse response();
    }

    @RestController
    static class ResponseController {
        private final StoredResponseSource source;

        ResponseController(StoredResponseSource source) {
            this.source = source;
        }

        @GetMapping(PATH)
        ResponseEntity<byte[]> response() {
            return StoredResponseHttpAdapter.toResponseEntity(source.response());
        }
    }
}
