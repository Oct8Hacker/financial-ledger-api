package io.github.oct8hacker.ledger.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class StoredResponseTest {
    @Test
    void preservesExactBodyBytesAndMetadata() {
        byte[] body = "{\"currency\":\"₹\"}\n".getBytes(StandardCharsets.UTF_8);
        byte[] expected = body.clone();
        var response = new StoredResponse(201, body, "/v1/transfers/123");

        body[0] = 0;
        response.body()[0] = 0;

        assertThat(response.body()).containsExactly(expected);
        assertThat(response.status()).isEqualTo(201);
        assertThat(response.location()).isEqualTo("/v1/transfers/123");
    }
}
