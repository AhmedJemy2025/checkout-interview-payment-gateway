package com.checkout.payment.gateway.exception;

import com.checkout.payment.gateway.controller.PaymentGatewayController;
import com.checkout.payment.gateway.enums.PaymentStatus;
import com.checkout.payment.gateway.metrics.PaymentMetrics;
import com.checkout.payment.gateway.model.ErrorResponse;
import com.checkout.payment.gateway.model.FailedPaymentResponse;
import com.checkout.payment.gateway.model.RejectedPaymentResponse;
import com.fasterxml.jackson.databind.JsonMappingException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@ControllerAdvice
public class CommonExceptionHandler {

  private static final Logger LOG = LoggerFactory.getLogger(CommonExceptionHandler.class);

  private final PaymentMetrics metrics;

  public CommonExceptionHandler(PaymentMetrics metrics) {
    this.metrics = metrics;
  }

  @ExceptionHandler(PaymentRejectedException.class)
  public ResponseEntity<RejectedPaymentResponse> handleRejected(PaymentRejectedException ex) {
    return ResponseEntity.badRequest().body(new RejectedPaymentResponse(ex.getErrors()));
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<RejectedPaymentResponse> handleMissingFields(
      MethodArgumentNotValidException ex) {
    List<String> errors = ex.getBindingResult().getFieldErrors().stream()
        .map(FieldError::getDefaultMessage)
        .distinct()
        .sorted()
        .toList();
    LOG.warn("Payment rejected: {}", errors);
    metrics.paymentProcessed(PaymentStatus.REJECTED);
    return ResponseEntity.badRequest().body(new RejectedPaymentResponse(errors));
  }

  // Jackson messages can include the offending value (e.g. a card number), so only the field
  // name is ever reported or logged.
  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<RejectedPaymentResponse> handleUnreadable(
      HttpMessageNotReadableException ex) {
    String error = ex.getCause() instanceof JsonMappingException mappingException
        && !mappingException.getPath().isEmpty()
        ? mappingException.getPath().get(mappingException.getPath().size() - 1).getFieldName()
            + " has an invalid value"
        : "request body is not valid JSON";
    LOG.warn("Payment rejected: {}", error);
    metrics.paymentProcessed(PaymentStatus.REJECTED);
    return ResponseEntity.badRequest().body(new RejectedPaymentResponse(List.of(error)));
  }

  @ExceptionHandler(PaymentFailedException.class)
  public ResponseEntity<FailedPaymentResponse> handleFailed(PaymentFailedException ex) {
    ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.BAD_GATEWAY);
    if (ex.isReplayed()) {
      response.header(PaymentGatewayController.REPLAYED_HEADER, "true");
    }
    return response.body(new FailedPaymentResponse(
        ex.getPayment().id(), PaymentStatus.FAILED, "Acquiring bank unavailable"));
  }

  @ExceptionHandler(IdempotencyKeyMismatchException.class)
  public ResponseEntity<ErrorResponse> handleKeyMismatch(IdempotencyKeyMismatchException ex) {
    LOG.warn(ex.getMessage());
    return ResponseEntity.unprocessableEntity()
        .body(new ErrorResponse("Idempotency-Key was used with a different request"));
  }

  @ExceptionHandler(IdempotencyKeyInProgressException.class)
  public ResponseEntity<ErrorResponse> handleKeyInProgress(IdempotencyKeyInProgressException ex) {
    LOG.warn(ex.getMessage());
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(new ErrorResponse("A request with this Idempotency-Key is in progress"));
  }

  @ExceptionHandler({PaymentNotFoundException.class, MethodArgumentTypeMismatchException.class})
  public ResponseEntity<ErrorResponse> handleNotFound(Exception ex) {
    LOG.info("Payment not found: {}", ex.getMessage());
    return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse("Payment not found"));
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex) {
    if (ex instanceof org.springframework.web.ErrorResponse frameworkError) {
      return ResponseEntity.status(frameworkError.getStatusCode())
          .headers(frameworkError.getHeaders())
          .body(new ErrorResponse(frameworkError.getBody().getDetail()));
    }
    LOG.error("Unexpected error", ex);
    return ResponseEntity.internalServerError().body(new ErrorResponse("Internal server error"));
  }
}
