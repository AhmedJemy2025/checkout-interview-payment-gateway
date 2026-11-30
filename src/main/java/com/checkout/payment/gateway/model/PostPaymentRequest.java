package com.checkout.payment.gateway.model;

import com.fasterxml.jackson.annotation.JsonProperty;

public record PostPaymentRequest(
    @JsonProperty("card_number") String cardNumber,
    @JsonProperty("expiry_month") Integer expiryMonth,
    @JsonProperty("expiry_year") Integer expiryYear,
    @JsonProperty("currency") String currency,
    @JsonProperty("amount") Integer amount,
    @JsonProperty("cvv") String cvv) {

  private static final int VISIBLE_DIGITS = 4;

  @Override
  public String toString() {
    return "PostPaymentRequest{" +
        "cardNumber=" + maskCardNumber(cardNumber) +
        ", expiryMonth=" + expiryMonth +
        ", expiryYear=" + expiryYear +
        ", currency='" + currency + '\'' +
        ", amount=" + amount +
        ", cvv=" + (cvv == null ? null : "***") +
        '}';
  }

  private static String maskCardNumber(String cardNumber) {
    if (cardNumber == null) {
      return null;
    }
    if (cardNumber.length() <= VISIBLE_DIGITS) {
      return "***";
    }
    int maskedLength = cardNumber.length() - VISIBLE_DIGITS;
    return "*".repeat(maskedLength) + cardNumber.substring(maskedLength);
  }
}
