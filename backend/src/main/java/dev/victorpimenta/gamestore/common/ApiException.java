package dev.victorpimenta.gamestore.common;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/** An expected failure, rendered as RFC 9457 problem+json with a stable machine-readable code. */
public class ApiException extends RuntimeException {

  private final HttpStatus status;
  private final String code;
  private final Map<String, Object> extras = new LinkedHashMap<>();

  public ApiException(HttpStatus status, String code, String detail) {
    super(detail);
    this.status = status;
    this.code = code;
  }

  public static ApiException notFound(String what) {
    return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", what + " not found");
  }

  public static ApiException invalidField(String field, String message) {
    return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Validation failed")
        .with("errors", List.of(new FieldProblem(field, message)));
  }

  public ApiException with(String key, Object value) {
    extras.put(key, value);
    return this;
  }

  ProblemDetail toProblem() {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, getMessage());
    problem.setProperty("code", code);
    extras.forEach(problem::setProperty);
    return problem;
  }

  record FieldProblem(String field, String message) {}
}
