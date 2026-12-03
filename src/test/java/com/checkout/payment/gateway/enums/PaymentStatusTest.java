package com.checkout.payment.gateway.enums;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PaymentStatusTest {

  private final ObjectMapper objectMapper = new ObjectMapper();

  @ParameterizedTest
  @CsvSource({
      "AUTHORIZED, Authorized",
      "DECLINED, Declined",
      "FAILED, Failed"
  })
  void serializesToDisplayName(PaymentStatus status, String expected) throws Exception {
    assertThat(objectMapper.writeValueAsString(status)).isEqualTo("\"" + expected + "\"");
  }

  @Test
  void onlyHoldsStatusesAStoredPaymentCanHave() {
    assertThat(PaymentStatus.values()).containsExactly(
        PaymentStatus.AUTHORIZED, PaymentStatus.DECLINED, PaymentStatus.FAILED);
  }
}
