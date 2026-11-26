package io.github.oct8hacker.ledger.health;

/**
 * Body of a successful {@code GET /v1/health}.
 *
 * @param status   the service status, {@code ok} when the request was served
 * @param database the database status, {@code ok} when the read-only query succeeded
 */
public record HealthResponse(String status, String database) {

    /** The response when the service and the database are both working. */
    public static HealthResponse ok() {
        return new HealthResponse("ok", "ok");
    }
}
