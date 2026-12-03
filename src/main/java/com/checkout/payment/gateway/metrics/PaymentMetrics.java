package com.checkout.payment.gateway.metrics;

import com.checkout.payment.gateway.client.BankPaymentResult;
import com.checkout.payment.gateway.enums.PaymentStatus;
import com.checkout.payment.gateway.exception.BankUnavailableException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * Payment metrics. Tags only ever take a small fixed set of values; never tag with payment ids,
 * amounts or card data.
 */
@Component
public class PaymentMetrics {

  private final MeterRegistry registry;

  public PaymentMetrics(MeterRegistry registry) {
    this.registry = registry;
  }

  public void paymentProcessed(PaymentStatus status) {
    countProcessed(status.name().toLowerCase());
  }

  public void paymentRejected() {
    countProcessed("rejected");
  }

  private void countProcessed(String status) {
    Counter.builder("payments.processed")
        .description("Payments processed by the gateway, by final status")
        .tag("status", status)
        .register(registry)
        .increment();
  }

  public BankPaymentResult timeBankCall(Supplier<BankPaymentResult> bankCall) {
    Timer.Sample sample = Timer.start(registry);
    String outcome = "error";
    try {
      BankPaymentResult result = bankCall.get();
      outcome = result.authorized() ? "authorized" : "declined";
      return result;
    } catch (BankUnavailableException e) {
      outcome = "unavailable";
      throw e;
    } finally {
      sample.stop(Timer.builder("bank.request.duration")
          .description("Time taken by the acquiring bank to respond")
          .tag("outcome", outcome)
          .register(registry));
    }
  }
}
