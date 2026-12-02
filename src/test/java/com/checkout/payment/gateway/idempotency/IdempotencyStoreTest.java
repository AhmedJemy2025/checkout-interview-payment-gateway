package com.checkout.payment.gateway.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import com.checkout.payment.gateway.idempotency.IdempotencyStore.Outcome;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class IdempotencyStoreTest {

  private final IdempotencyStore store = new IdempotencyStore();

  @Test
  void reservesNewKey() {
    assertThat(store.reserve("key-1", "fp").outcome()).isEqualTo(Outcome.NEW);
  }

  @Test
  void reportsInProgressWhileFirstRequestRuns() {
    store.reserve("key-1", "fp");

    assertThat(store.reserve("key-1", "fp").outcome()).isEqualTo(Outcome.IN_PROGRESS);
  }

  @Test
  void replaysCompletedKeyWithSameFingerprint() {
    UUID resourceId = UUID.randomUUID();
    store.reserve("key-1", "fp");
    store.complete("key-1", resourceId);

    IdempotencyStore.Reservation reservation = store.reserve("key-1", "fp");

    assertThat(reservation.outcome()).isEqualTo(Outcome.REPLAY);
    assertThat(reservation.resourceId()).isEqualTo(resourceId);
  }

  @Test
  void reportsMismatchForDifferentFingerprint() {
    store.reserve("key-1", "fp");
    store.complete("key-1", UUID.randomUUID());

    assertThat(store.reserve("key-1", "other-fp").outcome()).isEqualTo(Outcome.MISMATCH);
  }

  @Test
  void reportsMismatchForDifferentFingerprintWhileInProgress() {
    store.reserve("key-1", "fp");

    assertThat(store.reserve("key-1", "other-fp").outcome()).isEqualTo(Outcome.MISMATCH);
  }

  @Test
  void releasedKeyCanBeReservedAgain() {
    store.reserve("key-1", "fp");
    store.release("key-1");

    assertThat(store.reserve("key-1", "other-fp").outcome()).isEqualTo(Outcome.NEW);
  }

  @Test
  void keysAreIndependent() {
    store.reserve("key-1", "fp");

    assertThat(store.reserve("key-2", "fp").outcome()).isEqualTo(Outcome.NEW);
  }

  @Test
  void onlyOneConcurrentRequestReservesTheSameKey() throws Exception {
    int threads = 50;
    CountDownLatch start = new CountDownLatch(1);
    List<Callable<Outcome>> tasks = IntStream.range(0, threads)
        .<Callable<Outcome>>mapToObj(i -> () -> {
          start.await();
          return store.reserve("same-key", "fp").outcome();
        })
        .toList();

    ExecutorService executor = Executors.newFixedThreadPool(threads);
    try {
      List<Future<Outcome>> futures = tasks.stream().map(executor::submit).toList();
      start.countDown();
      List<Outcome> outcomes = futures.stream().map(f -> {
        try {
          return f.get();
        } catch (Exception e) {
          throw new IllegalStateException(e);
        }
      }).toList();

      assertThat(outcomes).filteredOn(o -> o == Outcome.NEW).hasSize(1);
      assertThat(outcomes).filteredOn(o -> o == Outcome.IN_PROGRESS).hasSize(threads - 1);
    } finally {
      executor.shutdown();
    }
  }
}
