package io.github.oct8hacker.ledger.health;

import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only health check used by the local-check skill (SRS 4.1, SK-2).
 *
 * <ul>
 *   <li>Database reachable: 200 with {@code {"status":"ok","database":"ok"}}.</li>
 *   <li>Database unreachable: 503 with RFC 9457 problem details and no internal details
 *       (IF-10, IF-11).</li>
 *   <li>Any other method: 405, from Spring MVC.</li>
 * </ul>
 */
@RestController
@RequestMapping("/v1/health")
public class HealthController {

    static final URI DATABASE_UNAVAILABLE = URI.create("/problems/database-unavailable");

    private static final Logger LOG = LoggerFactory.getLogger(HealthController.class);

    private final DatabaseHealthCheck databaseHealthCheck;

    public HealthController(DatabaseHealthCheck databaseHealthCheck) {
        this.databaseHealthCheck = databaseHealthCheck;
    }

    /** Runs the read-only database query and reports the result. */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> health() {
        try {
            databaseHealthCheck.check();
            return ResponseEntity.ok(HealthResponse.ok());
        } catch (DataAccessException | TransactionException ex) {
            // Log only the exception type: the message can contain connection details (NFR-10).
            LOG.warn("Health check failed: database unavailable ({})", ex.getClass().getSimpleName());
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                    HttpStatus.SERVICE_UNAVAILABLE, "The database did not respond. Try again later.");
            problem.setType(DATABASE_UNAVAILABLE);
            problem.setTitle("Database unavailable");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(problem);
        }
    }
}
