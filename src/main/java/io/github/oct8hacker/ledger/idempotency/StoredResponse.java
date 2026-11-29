package io.github.oct8hacker.ledger.idempotency;

public record StoredResponse(int status, byte[] body, String location) {
    public StoredResponse {
        body = body.clone();
    }

    @Override
    public byte[] body() {
        return body.clone();
    }
}
