package io.github.oct8hacker.ledger.reconciliation;

import io.github.oct8hacker.ledger.chain.CheckpointStore;
import io.github.oct8hacker.ledger.chain.CheckpointStore.Anchor;
import io.github.oct8hacker.ledger.security.AdminKey;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.time.DateTimeException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReconciliationController {
    private static final Logger LOG = LoggerFactory.getLogger(ReconciliationController.class);

    private final AdminKey adminKey;
    private final CheckpointStore checkpoints;
    private final ReconciliationService service;

    public ReconciliationController(AdminKey adminKey, CheckpointStore checkpoints, ReconciliationService service) {
        this.adminKey = adminKey;
        this.checkpoints = checkpoints;
        this.service = service;
    }

    @GetMapping("/v1/reconciliation")
    public ResponseEntity<?> reconcile(@RequestHeader HttpHeaders headers) {
        if (!adminKey.accepts(headers.get(AdminKey.HEADER))) {
            LOG.warn("Reconciliation rejected an invalid or missing admin credential");
            return problem(HttpStatus.UNAUTHORIZED, "admin-key-required", "Admin key required",
                    "Supply a valid admin key in the X-Admin-Key header.");
        }

        List<Anchor> anchors;
        try {
            anchors = checkpoints.capture();
        } catch (IOException | UncheckedIOException | IllegalArgumentException | DateTimeException ex) {
            LOG.warn("Reconciliation could not capture retained checkpoints ({})", ex.getClass().getSimpleName());
            return problem(HttpStatus.SERVICE_UNAVAILABLE, "checkpoint-unavailable", "Checkpoints unavailable",
                    "The retained checkpoints could not be read or validated.");
        }

        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.scan(anchors));
        } catch (DataAccessException | TransactionException ex) {
            LOG.warn("Reconciliation could not complete the database scan ({})", ex.getClass().getSimpleName());
            return problem(HttpStatus.SERVICE_UNAVAILABLE, "database-unavailable", "Database unavailable",
                    "The ledger scan could not complete. Try again later.");
        }
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String type, String title, String detail) {
        var body = ProblemDetail.forStatusAndDetail(status, detail);
        body.setType(URI.create("/problems/" + type));
        body.setTitle(title);
        var response = ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (status == HttpStatus.UNAUTHORIZED) {
            response.header(HttpHeaders.WWW_AUTHENTICATE, "ApiKey realm=\"ledger\"");
        }
        return response.body(body);
    }
}
