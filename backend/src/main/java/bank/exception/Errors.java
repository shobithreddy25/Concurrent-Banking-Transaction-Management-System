package bank.exception;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.LoggerFactory;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class Errors {
  public record Error(String message) {}

  @ExceptionHandler(ResponseStatusException.class)
  ResponseEntity<Error> status(ResponseStatusException e) {
    return ResponseEntity.status(e.getStatusCode()).body(new Error(e.getReason()));
  }

  @ExceptionHandler({
    IllegalArgumentException.class,
    ServletRequestBindingException.class,
    MethodArgumentTypeMismatchException.class,
    ConstraintViolationException.class,
    HttpMessageNotReadableException.class,
    MethodArgumentNotValidException.class
  })
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  Error invalid() {
    return new Error("Check the supplied fields");
  }

  @ExceptionHandler({
    DataIntegrityViolationException.class,
    OptimisticLockingFailureException.class
  })
  @ResponseStatus(HttpStatus.CONFLICT)
  Error conflict() {
    return new Error("Duplicate or conflicting update");
  }

  @ExceptionHandler(Exception.class)
  @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
  Error unexpected(Exception e) {
    LoggerFactory.getLogger(Errors.class).error("Request failure", e);
    return new Error("Request could not be completed");
  }
}
