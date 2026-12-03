package com.checkout.payment.gateway.model;

import java.util.List;

public record RejectedPaymentResponse(String status, List<String> errors) {

  private static final String REJECTED = "Rejected";

  public RejectedPaymentResponse(List<String> errors) {
    this(REJECTED, errors);
  }
}
