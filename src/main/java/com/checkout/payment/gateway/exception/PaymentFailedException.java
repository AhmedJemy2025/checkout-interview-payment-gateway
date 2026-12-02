package com.checkout.payment.gateway.exception;

import com.checkout.payment.gateway.model.Payment;

public class PaymentFailedException extends RuntimeException {

  private final transient Payment payment;
  private final boolean replayed;

  public PaymentFailedException(Payment payment, Throwable cause) {
    super("Payment " + payment.id() + " failed: " + cause.getMessage(), cause);
    this.payment = payment;
    this.replayed = false;
  }

  private PaymentFailedException(Payment payment) {
    super("Payment " + payment.id() + " previously failed");
    this.payment = payment;
    this.replayed = true;
  }

  public static PaymentFailedException replayOf(Payment payment) {
    return new PaymentFailedException(payment);
  }

  public Payment getPayment() {
    return payment;
  }

  public boolean isReplayed() {
    return replayed;
  }
}
