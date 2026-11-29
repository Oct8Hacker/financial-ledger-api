package io.github.oct8hacker.ledger.api;

import java.net.URI;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** Common Problem Details shape for live errors and stored posting rejections. */
final class PostingProblem {
    private PostingProblem() {
    }

    static ProblemDetail body(HttpStatus status, String type, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("/problems/" + type));
        problem.setTitle(title);
        problem.setProperty("code", type.replace('-', '_'));
        return problem;
    }

    static ErrorResponseException exception(ProblemDetail problem) {
        var error = new ErrorResponseException(HttpStatus.valueOf(problem.getStatus()), problem, null);
        error.getHeaders().setCacheControl(CacheControl.noStore());
        return error;
    }
}
