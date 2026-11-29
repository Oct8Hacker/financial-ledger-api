package io.github.oct8hacker.ledger.api;

import io.github.oct8hacker.ledger.idempotency.StoredResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Adapts an already rendered response for HTTP without changing its body bytes (FR-2.4). */
public final class StoredResponseHttpAdapter {
    private StoredResponseHttpAdapter() {
    }

    public static ResponseEntity<byte[]> toResponseEntity(StoredResponse response) {
        HttpStatusCode status = HttpStatusCode.valueOf(response.status());
        MediaType contentType = status.is4xxClientError() ? MediaType.APPLICATION_PROBLEM_JSON
                : MediaType.APPLICATION_JSON;
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status).contentType(contentType)
                .cacheControl(CacheControl.noStore());
        if (response.location() != null) {
            builder.header(HttpHeaders.LOCATION, response.location());
        }
        return builder.body(response.body());
    }
}
