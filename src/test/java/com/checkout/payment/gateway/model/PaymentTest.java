package com.checkout.payment.gateway.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.checkout.payment.gateway.enums.PaymentStatus;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PaymentTest {

  private static final UUID ID = UUID.fromString("6f1c2b4e-8d3a-4f6b-9c2e-1a2b3c4d5e6f");

  @Test
  void copiesRequestDetailsAndOutcome() {
    PostPaymentRequest request =
        new PostPaymentRequest("2222405343248877", 4, 2028, "GBP", 100, "123");

    Payment payment = Payment.from(ID, request, PaymentStatus.AUTHORIZED, "auth-code");

    assertThat(payment.id()).isEqualTo(ID);
    assertThat(payment.status()).isEqualTo(PaymentStatus.AUTHORIZED);
    assertThat(payment.cardNumberLastFour()).isEqualTo("8877");
    assertThat(payment.expiryMonth()).isEqualTo(4);
    assertThat(payment.expiryYear()).isEqualTo(2028);
    assertThat(payment.currency()).isEqualTo("GBP");
    assertThat(payment.amount()).isEqualTo(100);
    assertThat(payment.authorizationCode()).isEqualTo("auth-code");
  }

  @Test
  void keepsLeadingZeroInLastFourDigits() {
    PostPaymentRequest request =
        new PostPaymentRequest("2222405343240123", 4, 2028, "GBP", 100, "123");

    Payment payment = Payment.from(ID, request, PaymentStatus.DECLINED, null);

    assertThat(payment.cardNumberLastFour()).isEqualTo("0123");
  }

  @Test
  void hasNoFieldForFullCardNumberOrCvv() {
    assertThat(Arrays.stream(Payment.class.getRecordComponents()).map(RecordComponent::getName))
        .doesNotContain("cardNumber", "cvv");
  }

  @Test
  void toStringDoesNotContainFullCardNumberOrCvv() {
    PostPaymentRequest request =
        new PostPaymentRequest("2222405343248877", 4, 2028, "GBP", 100, "987");

    String text = Payment.from(ID, request, PaymentStatus.AUTHORIZED, "auth-code").toString();

    assertThat(text).doesNotContain("2222405343248877").doesNotContain("987");
  }
}
