package com.checkout.payment.gateway.idempotency;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class IdempotencyStore {

  public enum Outcome { NEW, IN_PROGRESS, REPLAY, MISMATCH }

  public record Reservation(Outcome outcome, UUID paymentId) {
  }

  private record Entry(String fingerprint, UUID paymentId) {
  }

  private final Map<String, Entry> entries = new ConcurrentHashMap<>();

  public Reservation reserve(String key, String fingerprint) {
    Entry existing = entries.putIfAbsent(key, new Entry(fingerprint, null));
    if (existing == null) {
      return new Reservation(Outcome.NEW, null);
    }
    if (!existing.fingerprint().equals(fingerprint)) {
      return new Reservation(Outcome.MISMATCH, null);
    }
    if (existing.paymentId() == null) {
      return new Reservation(Outcome.IN_PROGRESS, null);
    }
    return new Reservation(Outcome.REPLAY, existing.paymentId());
  }

  public void complete(String key, UUID paymentId) {
    entries.computeIfPresent(key, (k, entry) -> new Entry(entry.fingerprint(), paymentId));
  }

  public void release(String key) {
    entries.remove(key);
  }
}
