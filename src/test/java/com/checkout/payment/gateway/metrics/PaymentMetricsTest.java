package com.checkout.payment.gateway.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.checkout.payment.gateway.client.BankPaymentResult;
import com.checkout.payment.gateway.enums.PaymentStatus;
import com.checkout.payment.gateway.exception.BankUnavailableException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class PaymentMetricsTest {

  private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
  private final PaymentMetrics metrics = new PaymentMetrics(registry);

  @ParameterizedTest
  @EnumSource(PaymentStatus.class)
  void countsProcessedPaymentsByStatus(PaymentStatus status) {
    metrics.paymentProcessed(status);
    metrics.paymentProcessed(status);

    assertThat(processedCount(status)).isEqualTo(2);
  }

  @Test
  void countsRejectedRequestsUnderTheSameMetric() {
    metrics.paymentRejected();

    var counter = registry.find("payments.processed").tag("status", "rejected").counter();
    assertThat(counter).isNotNull();
    assertThat(counter.count()).isEqualTo(1);
  }

  @Test
  void keepsStatusCountsSeparate() {
    metrics.paymentProcessed(PaymentStatus.AUTHORIZED);
    metrics.paymentProcessed(PaymentStatus.DECLINED);

    assertThat(processedCount(PaymentStatus.AUTHORIZED)).isEqualTo(1);
    assertThat(processedCount(PaymentStatus.DECLINED)).isEqualTo(1);
    assertThat(processedCount(PaymentStatus.FAILED)).isZero();
  }

  @Test
  void timesAuthorizedBankCall() {
    BankPaymentResult result = metrics.timeBankCall(() -> new BankPaymentResult(true, "code"));

    assertThat(result.authorized()).isTrue();
    assertThat(bankCallCount("authorized")).isEqualTo(1);
  }

  @Test
  void timesDeclinedBankCall() {
    metrics.timeBankCall(() -> new BankPaymentResult(false, null));

    assertThat(bankCallCount("declined")).isEqualTo(1);
  }

  @Test
  void timesUnavailableBankCallAndRethrows() {
    assertThatThrownBy(() -> metrics.timeBankCall(() -> {
      throw new BankUnavailableException("503", null);
    })).isInstanceOf(BankUnavailableException.class);

    assertThat(bankCallCount("unavailable")).isEqualTo(1);
  }

  @Test
  void timesUnexpectedBankErrorAndRethrows() {
    assertThatThrownBy(() -> metrics.timeBankCall(() -> {
      throw new IllegalStateException("400 from bank");
    })).isInstanceOf(IllegalStateException.class);

    assertThat(bankCallCount("error")).isEqualTo(1);
  }

  private double processedCount(PaymentStatus status) {
    var counter = registry.find("payments.processed")
        .tag("status", status.name().toLowerCase()).counter();
    return counter == null ? 0 : counter.count();
  }

  private long bankCallCount(String outcome) {
    var timer = registry.find("bank.request.duration").tag("outcome", outcome).timer();
    return timer == null ? 0 : timer.count();
  }
}
