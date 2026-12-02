package com.checkout.payment.gateway.exception;

public class IdempotencyKeyMismatchException extends RuntimeException {

  public IdempotencyKeyMismatchException(String key) {
    super("Idempotency-Key " + key + " was used with a different request");
  }
}
