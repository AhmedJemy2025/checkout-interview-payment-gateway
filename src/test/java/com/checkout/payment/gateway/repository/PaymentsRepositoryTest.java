package com.checkout.payment.gateway.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.checkout.payment.gateway.enums.PaymentStatus;
import com.checkout.payment.gateway.model.Payment;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class PaymentsRepositoryTest {

  private final PaymentsRepository repository = new PaymentsRepository();

  private static Payment payment() {
    return new Payment(UUID.randomUUID(), PaymentStatus.AUTHORIZED, "8877", 4, 2028, "GBP", 100,
        "auth-code");
  }

  @Test
  void returnsStoredPaymentById() {
    Payment payment = payment();

    repository.add(payment);

    assertThat(repository.get(payment.id())).contains(payment);
  }

  @Test
  void returnsEmptyForUnknownId() {
    assertThat(repository.get(UUID.randomUUID())).isEmpty();
  }

  @Test
  void keepsEveryPaymentWhenAddedConcurrently() throws Exception {
    List<Payment> payments = IntStream.range(0, 2_000).mapToObj(i -> payment()).toList();
    List<Callable<Void>> tasks = payments.stream()
        .<Callable<Void>>map(payment -> () -> {
          repository.add(payment);
          return null;
        })
        .toList();

    ExecutorService executor = Executors.newFixedThreadPool(16);
    try {
      executor.invokeAll(tasks);
    } finally {
      executor.shutdown();
    }

    assertThat(payments).allSatisfy(payment ->
        assertThat(repository.get(payment.id())).contains(payment));
  }
}
