package com.checkout.payment.gateway.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import com.checkout.payment.gateway.model.PostPaymentRequest;
import org.junit.jupiter.api.Test;

class RequestFingerprintTest {

  private static final PostPaymentRequest REQUEST =
      new PostPaymentRequest("2222405343248877", 4, 2028, "GBP", 100, "123");

  private final RequestFingerprint fingerprint = new RequestFingerprint();

  @Test
  void isStableForSameRequest() {
    PostPaymentRequest copy =
        new PostPaymentRequest("2222405343248877", 4, 2028, "GBP", 100, "123");

    assertThat(fingerprint.of(copy)).isEqualTo(fingerprint.of(REQUEST));
  }

  @Test
  void changesWhenAnyPaymentFieldChanges() {
    String original = fingerprint.of(REQUEST);

    assertThat(fingerprint.of(new PostPaymentRequest("2222405343248879", 4, 2028, "GBP", 100, "123")))
        .isNotEqualTo(original);
    assertThat(fingerprint.of(new PostPaymentRequest("2222405343248877", 5, 2028, "GBP", 100, "123")))
        .isNotEqualTo(original);
    assertThat(fingerprint.of(new PostPaymentRequest("2222405343248877", 4, 2029, "GBP", 100, "123")))
        .isNotEqualTo(original);
    assertThat(fingerprint.of(new PostPaymentRequest("2222405343248877", 4, 2028, "USD", 100, "123")))
        .isNotEqualTo(original);
    assertThat(fingerprint.of(new PostPaymentRequest("2222405343248877", 4, 2028, "GBP", 101, "123")))
        .isNotEqualTo(original);
  }

  @Test
  void ignoresCvvBecauseItMustNeverBeStored() {
    PostPaymentRequest differentCvv =
        new PostPaymentRequest("2222405343248877", 4, 2028, "GBP", 100, "999");

    assertThat(fingerprint.of(differentCvv)).isEqualTo(fingerprint.of(REQUEST));
  }

  @Test
  void doesNotRevealCardNumber() {
    assertThat(fingerprint.of(REQUEST))
        .doesNotContain("2222405343248877")
        .doesNotContain("8877")
        .hasSize(64);
  }

  @Test
  void differsBetweenInstancesBecauseKeyIsRandom() {
    assertThat(new RequestFingerprint().of(REQUEST)).isNotEqualTo(fingerprint.of(REQUEST));
  }

  @Test
  void handlesMissingFields() {
    PostPaymentRequest empty = new PostPaymentRequest(null, null, null, null, null, null);

    assertThat(fingerprint.of(empty)).hasSize(64);
  }
}
