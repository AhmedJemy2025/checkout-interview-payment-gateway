package com.checkout.payment.gateway.model;

import com.fasterxml.jackson.annotation.JsonProperty;

public record PostPaymentRequest(
    @JsonProperty("card_number") String cardNumber,
    @JsonProperty("expiry_month") Integer expiryMonth,
    @JsonProperty("expiry_year") Integer expiryYear,
    @JsonProperty("currency") String currency,
    @JsonProperty("amount") Integer amount,
    @JsonProperty("cvv") String cvv) {

  @Override
  public String toString() {
    return "PostPaymentRequest{" +
        "cardNumber=" + CardNumberMasker.mask(cardNumber) +
        ", expiryMonth=" + expiryMonth +
        ", expiryYear=" + expiryYear +
        ", currency='" + currency + '\'' +
        ", amount=" + amount +
        ", cvv=" + (cvv == null ? null : "***") +
        '}';
  }
}
