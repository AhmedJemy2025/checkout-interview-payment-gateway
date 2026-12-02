package com.checkout.payment.gateway.service;

import com.checkout.payment.gateway.client.AcquiringBankClient;
import com.checkout.payment.gateway.client.BankPaymentResult;
import com.checkout.payment.gateway.enums.PaymentStatus;
import com.checkout.payment.gateway.exception.BankUnavailableException;
import com.checkout.payment.gateway.exception.IdempotencyKeyInProgressException;
import com.checkout.payment.gateway.exception.IdempotencyKeyMismatchException;
import com.checkout.payment.gateway.exception.PaymentFailedException;
import com.checkout.payment.gateway.exception.PaymentNotFoundException;
import com.checkout.payment.gateway.exception.PaymentRejectedException;
import com.checkout.payment.gateway.idempotency.IdempotencyStore;
import com.checkout.payment.gateway.idempotency.IdempotencyStore.Reservation;
import com.checkout.payment.gateway.idempotency.RequestFingerprint;
import com.checkout.payment.gateway.metrics.PaymentMetrics;
import com.checkout.payment.gateway.model.Payment;
import com.checkout.payment.gateway.model.PostPaymentRequest;
import com.checkout.payment.gateway.repository.PaymentsRepository;
import com.checkout.payment.gateway.validation.PaymentRequestValidator;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class PaymentGatewayService {

  private static final Logger LOG = LoggerFactory.getLogger(PaymentGatewayService.class);

  private static final Pattern VALID_IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9_-]{1,64}");

  private final PaymentsRepository paymentsRepository;
  private final AcquiringBankClient bankClient;
  private final PaymentRequestValidator validator;
  private final IdempotencyStore idempotencyStore;
  private final RequestFingerprint requestFingerprint;
  private final PaymentMetrics metrics;

  public PaymentGatewayService(PaymentsRepository paymentsRepository,
      AcquiringBankClient bankClient, PaymentRequestValidator validator,
      IdempotencyStore idempotencyStore, RequestFingerprint requestFingerprint,
      PaymentMetrics metrics) {
    this.paymentsRepository = paymentsRepository;
    this.bankClient = bankClient;
    this.validator = validator;
    this.idempotencyStore = idempotencyStore;
    this.requestFingerprint = requestFingerprint;
    this.metrics = metrics;
  }

  public Payment getPaymentById(UUID id) {
    LOG.debug("Requesting access to payment with ID {}", id);
    return paymentsRepository.get(id).orElseThrow(() -> new PaymentNotFoundException(id));
  }

  public ProcessedPayment processPayment(PostPaymentRequest request, String idempotencyKey) {
    if (idempotencyKey == null) {
      return new ProcessedPayment(processPayment(request), false);
    }
    if (!VALID_IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
      throw new PaymentRejectedException(List.of(
          "Idempotency-Key must be 1-64 characters of letters, digits, '-' or '_'"));
    }

    Reservation reservation =
        idempotencyStore.reserve(idempotencyKey, requestFingerprint.of(request));
    return switch (reservation.outcome()) {
      case MISMATCH -> throw new IdempotencyKeyMismatchException(idempotencyKey);
      case IN_PROGRESS -> throw new IdempotencyKeyInProgressException(idempotencyKey);
      case REPLAY -> replay(reservation.resourceId(), idempotencyKey);
      case NEW -> processReserved(request, idempotencyKey);
    };
  }

  private ProcessedPayment replay(UUID paymentId, String idempotencyKey) {
    Payment previous = getPaymentById(paymentId);
    LOG.info("Payment {} replayed for Idempotency-Key {}", previous.id(), idempotencyKey);
    if (previous.status() == PaymentStatus.FAILED) {
      throw PaymentFailedException.replayOf(previous);
    }
    return new ProcessedPayment(previous, true);
  }

  private ProcessedPayment processReserved(PostPaymentRequest request, String idempotencyKey) {
    try {
      Payment payment = processPayment(request);
      idempotencyStore.complete(idempotencyKey, payment.id());
      return new ProcessedPayment(payment, false);
    } catch (PaymentFailedException e) {
      idempotencyStore.complete(idempotencyKey, e.getPayment().id());
      throw e;
    } catch (RuntimeException e) {
      idempotencyStore.release(idempotencyKey);
      throw e;
    }
  }

  public Payment processPayment(PostPaymentRequest request) {
    List<String> errors = validator.validate(request);
    if (!errors.isEmpty()) {
      LOG.warn("Payment rejected: {}", errors);
      metrics.paymentProcessed(PaymentStatus.REJECTED);
      throw new PaymentRejectedException(errors);
    }

    UUID id = UUID.randomUUID();
    BankPaymentResult result;
    try {
      result = metrics.timeBankCall(() -> bankClient.authorize(request));
    } catch (BankUnavailableException e) {
      Payment failed = Payment.from(id, request, PaymentStatus.FAILED, null);
      paymentsRepository.add(failed);
      metrics.paymentProcessed(PaymentStatus.FAILED);
      LOG.error("Payment {} failed: {}", id, e.getMessage());
      throw new PaymentFailedException(failed, e);
    }

    PaymentStatus status = result.authorized() ? PaymentStatus.AUTHORIZED : PaymentStatus.DECLINED;
    Payment payment = Payment.from(id, request, status, result.authorizationCode());
    paymentsRepository.add(payment);
    metrics.paymentProcessed(status);
    LOG.info("Payment {} processed: status={}, currency={}, amount={}",
        id, status.getName(), payment.currency(), payment.amount());
    return payment;
  }
}
