package dev.victorpimenta.gamestore.common;

import dev.victorpimenta.gamestore.common.ApiException.FieldProblem;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

  @ExceptionHandler(ApiException.class)
  ResponseEntity<ProblemDetail> handleApi(ApiException e) {
    ProblemDetail problem = e.toProblem();
    return ResponseEntity.status(problem.getStatus()).body(problem);
  }

  @ExceptionHandler(OptimisticLockingFailureException.class)
  ResponseEntity<ProblemDetail> handleStale(OptimisticLockingFailureException e) {
    return handleApi(
        new ApiException(
            HttpStatus.CONFLICT, "STALE_VERSION", "This record changed since you loaded it"));
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<ProblemDetail> handleUnexpected(Exception e) {
    log.error("Unhandled exception", e);
    return handleApi(
        new ApiException(
            HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Something went wrong"));
  }

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException e,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldProblem> errors =
        e.getBindingResult().getFieldErrors().stream()
            .map(ApiExceptionHandler::toFieldProblem)
            .toList();
    return handleExceptionInternal(e, withErrors(e.getBody(), errors), headers, status, request);
  }

  @Override
  protected ResponseEntity<Object> handleHandlerMethodValidationException(
      HandlerMethodValidationException e,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldProblem> errors =
        e.getParameterValidationResults().stream()
            .flatMap(
                result ->
                    result.getResolvableErrors().stream()
                        .map(
                            error ->
                                new FieldProblem(
                                    result.getMethodParameter().getParameterName(),
                                    error.getDefaultMessage())))
            .toList();
    return handleExceptionInternal(e, withErrors(e.getBody(), errors), headers, status, request);
  }

  /** Every other Spring MVC failure passes through here, so all of them carry a code. */
  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception e, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    ResponseEntity<Object> response =
        super.handleExceptionInternal(e, body, headers, status, request);
    if (response != null && response.getBody() instanceof ProblemDetail problem) {
      problem.setProperty("code", codeFor(status));
    }
    return response;
  }

  private static ProblemDetail withErrors(ProblemDetail problem, List<FieldProblem> errors) {
    problem.setDetail("Validation failed");
    problem.setProperty("errors", errors);
    return problem;
  }

  private static FieldProblem toFieldProblem(FieldError error) {
    return new FieldProblem(error.getField(), error.getDefaultMessage());
  }

  private static String codeFor(HttpStatusCode status) {
    return status.value() == 400 ? "VALIDATION_FAILED" : HttpStatus.valueOf(status.value()).name();
  }
}
