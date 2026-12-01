package com.checkout.payment.gateway.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.checkout.payment.gateway.enums.PaymentStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PaymentResponseTest {

  private final ObjectMapper objectMapper = new ObjectMapper();

  private static final Payment PAYMENT = new Payment(
      UUID.fromString("6f1c2b4e-8d3a-4f6b-9c2e-1a2b3c4d5e6f"),
      PaymentStatus.AUTHORIZED, "0123", 4, 2028, "GBP", 100, "secret-auth-code");

  @Test
  void serializesAllFieldsInSnakeCase() throws Exception {
    String json = objectMapper.writeValueAsString(PaymentResponse.from(PAYMENT));

    assertThat(objectMapper.readTree(json)).isEqualTo(objectMapper.readTree("""
        {
          "id": "6f1c2b4e-8d3a-4f6b-9c2e-1a2b3c4d5e6f",
          "status": "Authorized",
          "card_number_last_four": "0123",
          "expiry_month": 4,
          "expiry_year": 2028,
          "currency": "GBP",
          "amount": 100
        }
        """));
  }

  @Test
  void doesNotExposeAuthorizationCode() throws Exception {
    String json = objectMapper.writeValueAsString(PaymentResponse.from(PAYMENT));

    assertThat(json).doesNotContain("secret-auth-code").doesNotContain("authorization");
  }
}
