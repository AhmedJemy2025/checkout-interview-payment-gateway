package com.checkout.payment.gateway.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class PostPaymentRequestTest {

  private final ObjectMapper objectMapper = new ObjectMapper();

  @Test
  void deserializesSnakeCaseJson() throws Exception {
    String json = """
        {
          "card_number": "2222405343248877",
          "expiry_month": 4,
          "expiry_year": 2028,
          "currency": "GBP",
          "amount": 100,
          "cvv": "123"
        }
        """;

    PostPaymentRequest request = objectMapper.readValue(json, PostPaymentRequest.class);

    assertThat(request.cardNumber()).isEqualTo("2222405343248877");
    assertThat(request.expiryMonth()).isEqualTo(4);
    assertThat(request.expiryYear()).isEqualTo(2028);
    assertThat(request.currency()).isEqualTo("GBP");
    assertThat(request.amount()).isEqualTo(100);
    assertThat(request.cvv()).isEqualTo("123");
  }

  @Test
  void keepsLeadingZerosInCardNumberAndCvv() throws Exception {
    String json = """
        {"card_number": "0222405343248877", "cvv": "012"}
        """;

    PostPaymentRequest request = objectMapper.readValue(json, PostPaymentRequest.class);

    assertThat(request.cardNumber()).isEqualTo("0222405343248877");
    assertThat(request.cvv()).isEqualTo("012");
  }

  @Test
  void leavesMissingFieldsNullSoValidationCanDetectThem() throws Exception {
    PostPaymentRequest request = objectMapper.readValue("{}", PostPaymentRequest.class);

    assertThat(request.cardNumber()).isNull();
    assertThat(request.expiryMonth()).isNull();
    assertThat(request.expiryYear()).isNull();
    assertThat(request.currency()).isNull();
    assertThat(request.amount()).isNull();
    assertThat(request.cvv()).isNull();
  }

  @Test
  void toStringMasksCardNumberAndCvv() {
    PostPaymentRequest request =
        new PostPaymentRequest("2222405343248877", 4, 2028, "GBP", 100, "123");

    String text = request.toString();

    assertThat(text)
        .doesNotContain("2222405343248877")
        .doesNotContain("cvv=123")
        .contains("************8877")
        .contains("cvv=***");
  }

  @Test
  void toStringHandlesMissingAndShortCardNumbers() {
    assertThat(new PostPaymentRequest(null, null, null, null, null, null).toString())
        .contains("cardNumber=null")
        .contains("cvv=null");
    assertThat(new PostPaymentRequest("123", null, null, null, null, "1").toString())
        .contains("cardNumber=***")
        .doesNotContain("cardNumber=123");
  }
}
