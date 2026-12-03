package com.checkout.payment.gateway.model;

import com.checkout.payment.gateway.validation.ValidPaymentRequest;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@ValidPaymentRequest
public record PaymentRequest(
    @NotBlank(message = "card_number is required")
    @JsonProperty("card_number") String cardNumber,
    @NotNull(message = "expiry_month is required")
    @JsonProperty("expiry_month") Integer expiryMonth,
    @NotNull(message = "expiry_year is required")
    @JsonProperty("expiry_year") Integer expiryYear,
    @NotBlank(message = "currency is required")
    @JsonProperty("currency") String currency,
    @NotNull(message = "amount is required")
    @JsonProperty("amount") Integer amount,
    @NotBlank(message = "cvv is required")
    @JsonProperty("cvv") String cvv) {

  @Override
  public String toString() {
    return "PaymentRequest{" +
        "cardNumber=" + CardNumberMasker.mask(cardNumber) +
        ", expiryMonth=" + expiryMonth +
        ", expiryYear=" + expiryYear +
        ", currency='" + currency + '\'' +
        ", amount=" + amount +
        ", cvv=" + (cvv == null ? null : "***") +
        '}';
  }
}
