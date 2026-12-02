package com.checkout.payment.gateway.exception;

public class IdempotencyKeyInProgressException extends RuntimeException {

  public IdempotencyKeyInProgressException(String key) {
    super("A request with Idempotency-Key " + key + " is in progress");
  }
}
