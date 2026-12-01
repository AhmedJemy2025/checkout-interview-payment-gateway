package com.checkout.payment.gateway.model;

import com.checkout.payment.gateway.enums.PaymentStatus;
import java.util.UUID;

public record Payment(
    UUID id,
    PaymentStatus status,
    String cardNumberLastFour,
    int expiryMonth,
    int expiryYear,
    String currency,
    int amount,
    String authorizationCode) {

  public static Payment from(UUID id, PostPaymentRequest request, PaymentStatus status,
      String authorizationCode) {
    String cardNumber = request.cardNumber();
    return new Payment(
        id,
        status,
        cardNumber.substring(cardNumber.length() - 4),
        request.expiryMonth(),
        request.expiryYear(),
        request.currency(),
        request.amount(),
        authorizationCode);
  }
}
