package com.checkout.payment.gateway.exception;

import com.checkout.payment.gateway.model.Payment;

public class PaymentFailedException extends RuntimeException {

  private final transient Payment payment;

  public PaymentFailedException(Payment payment, Throwable cause) {
    super("Payment " + payment.id() + " failed: " + cause.getMessage(), cause);
    this.payment = payment;
  }

  public Payment getPayment() {
    return payment;
  }
}
