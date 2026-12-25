package uz.bekzod.moneytransfer.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** Base for business errors. Spring turns it into a ProblemDetail response. */
public abstract class ApiException extends ErrorResponseException {

    static final String CODE_PROPERTY = "code";

    protected ApiException(HttpStatus status, String code, String detail) {
        super(status, problem(status, code, detail), null);
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty(CODE_PROPERTY, code);
        return problem;
    }
}
