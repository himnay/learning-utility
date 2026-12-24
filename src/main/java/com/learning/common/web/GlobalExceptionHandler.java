package com.learning.common.web;

import com.learning.common.web.dto.ApiError;
import com.learning.notification.exception.NotificationConfigurationException;
import com.learning.notification.exception.NotificationDeliveryException;
import com.learning.qr.exception.QrDecodeException;
import com.learning.qr.exception.QrEncodeException;
import com.learning.totp.exception.TotpAccountNotFoundException;
import com.learning.totp.exception.TotpQrGenerationException;
import com.learning.totp.exception.TotpRateLimitExceededException;
import java.time.OffsetDateTime;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Maps every exception that escapes a controller to a consistent {@link ApiError} JSON body.
 * Extends {@link ResponseEntityExceptionHandler} so Spring MVC's own exceptions (malformed JSON, a
 * missing or mistyped parameter, an unsupported method or media type, an unknown path, an
 * oversized upload) keep their 4xx status instead of falling through to the catch-all 500.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  /** Bean Validation: 400 naming the first invalid field. */
  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    String message =
        ex.getBindingResult().getFieldErrors().stream()
            .findFirst()
            .map(f -> f.getField() + ": " + f.getDefaultMessage())
            .orElse("Validation failed");
    return respondWithObject(HttpStatus.BAD_REQUEST, headers, message);
  }

  /** Every other Spring MVC exception, with the status and detail Spring assigns to it. */
  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception ex, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
    HttpStatus status = HttpStatus.valueOf(statusCode.value());
    String message =
        body instanceof ProblemDetail problem && problem.getDetail() != null ? problem.getDetail() : ex.getMessage();
    return respondWithObject(status, headers, message);
  }

  @ExceptionHandler({QrDecodeException.class, QrEncodeException.class})
  public ResponseEntity<ApiError> handleUnusableQrInput(RuntimeException ex) {
    return respond(HttpStatus.BAD_REQUEST, ex.getMessage());
  }

  @ExceptionHandler(TotpAccountNotFoundException.class)
  public ResponseEntity<ApiError> handleTotpAccountNotFound(TotpAccountNotFoundException ex) {
    return respond(HttpStatus.NOT_FOUND, ex.getMessage());
  }

  @ExceptionHandler(TotpRateLimitExceededException.class)
  public ResponseEntity<ApiError> handleTotpRateLimit(TotpRateLimitExceededException ex) {
    return respond(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage());
  }

  @ExceptionHandler(TotpQrGenerationException.class)
  public ResponseEntity<ApiError> handleTotpQrGeneration(TotpQrGenerationException ex) {
    log.error("LEARNING_UTILITY | QR generation failed", ex);
    return respond(HttpStatus.INTERNAL_SERVER_ERROR, ex.getMessage());
  }

  @ExceptionHandler(NotificationConfigurationException.class)
  public ResponseEntity<ApiError> handleNotificationConfiguration(NotificationConfigurationException ex) {
    return respond(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage());
  }

  @ExceptionHandler(NotificationDeliveryException.class)
  public ResponseEntity<ApiError> handleNotificationDelivery(NotificationDeliveryException ex) {
    log.error("LEARNING_UTILITY | APNs delivery failed", ex);
    return respond(HttpStatus.BAD_GATEWAY, ex.getMessage());
  }

  /** The real message goes to the log only: it can hold SQL, table names or file paths. */
  @ExceptionHandler(Exception.class)
  public ResponseEntity<ApiError> handleUnexpected(Exception ex) {
    log.error("LEARNING_UTILITY | unhandled error", ex);
    return respond(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error, see the server log");
  }

  private static ResponseEntity<ApiError> respond(HttpStatus status, String message) {
    return jsonResponse(status).body(error(status, message));
  }

  /** Same answer for the methods inherited from Spring, which are typed as {@code ResponseEntity<Object>}. */
  private static ResponseEntity<Object> respondWithObject(HttpStatus status, HttpHeaders headers, String message) {
    return jsonResponse(status).headers(headers).body(error(status, message));
  }

  /** The explicit type matters for the image endpoints: their callers send {@code Accept: image/png}. */
  private static ResponseEntity.BodyBuilder jsonResponse(HttpStatus status) {
    return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON);
  }

  private static ApiError error(HttpStatus status, String message) {
    return new ApiError(OffsetDateTime.now(), status.value(), status.getReasonPhrase(), message);
  }
}
