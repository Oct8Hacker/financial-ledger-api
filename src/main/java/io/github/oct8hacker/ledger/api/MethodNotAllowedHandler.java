package io.github.oct8hacker.ledger.api;

import java.util.Set;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Gives every 405 the same Problem Details shape as the API's own errors (IF-10, IF-12): a
 * {@code /problems/method-not-allowed} type and {@code code}, {@code Cache-Control: no-store}, and Spring's
 * {@code Allow} header. Spring's default 405 has no type and no cache header. This applies to every route,
 * including PUT, PATCH and DELETE on transfers and ledger entries, which have no handler at all (FR-4.2).
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class MethodNotAllowedHandler {

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ProblemDetail> methodNotAllowed(HttpRequestMethodNotSupportedException ex) {
        // Only the request's own method name goes into the detail: never a path, header or parameter.
        ProblemDetail problem = PostingProblem.body(HttpStatus.METHOD_NOT_ALLOWED, "method-not-allowed",
                "Method not allowed", "This route does not support " + ex.getMethod() + ".");
        Set<HttpMethod> allowed = ex.getSupportedHttpMethods();
        HttpHeaders headers = new HttpHeaders();
        if (allowed != null && !allowed.isEmpty()) {
            headers.setAllow(allowed);
        }
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).headers(headers)
                .cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }
}
