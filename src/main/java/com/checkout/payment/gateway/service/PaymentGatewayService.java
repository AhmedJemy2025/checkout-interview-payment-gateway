package com.checkout.payment.gateway.service;

import com.checkout.payment.gateway.client.AcquiringBankClient;
import com.checkout.payment.gateway.client.BankPaymentResult;
import com.checkout.payment.gateway.enums.PaymentStatus;
import com.checkout.payment.gateway.exception.BankUnavailableException;
import com.checkout.payment.gateway.exception.PaymentFailedException;
import com.checkout.payment.gateway.exception.PaymentNotFoundException;
import com.checkout.payment.gateway.exception.PaymentRejectedException;
import com.checkout.payment.gateway.model.Payment;
import com.checkout.payment.gateway.model.PostPaymentRequest;
import com.checkout.payment.gateway.repository.PaymentsRepository;
import com.checkout.payment.gateway.validation.PaymentRequestValidator;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class PaymentGatewayService {

  private static final Logger LOG = LoggerFactory.getLogger(PaymentGatewayService.class);

  private final PaymentsRepository paymentsRepository;
  private final AcquiringBankClient bankClient;
  private final PaymentRequestValidator validator;

  public PaymentGatewayService(PaymentsRepository paymentsRepository,
      AcquiringBankClient bankClient, PaymentRequestValidator validator) {
    this.paymentsRepository = paymentsRepository;
    this.bankClient = bankClient;
    this.validator = validator;
  }

  public Payment getPaymentById(UUID id) {
    LOG.debug("Requesting access to payment with ID {}", id);
    return paymentsRepository.get(id).orElseThrow(() -> new PaymentNotFoundException(id));
  }

  public Payment processPayment(PostPaymentRequest request) {
    List<String> errors = validator.validate(request);
    if (!errors.isEmpty()) {
      LOG.warn("Payment rejected: {}", errors);
      throw new PaymentRejectedException(errors);
    }

    UUID id = UUID.randomUUID();
    BankPaymentResult result;
    try {
      result = bankClient.authorize(request);
    } catch (BankUnavailableException e) {
      Payment failed = Payment.from(id, request, PaymentStatus.FAILED, null);
      paymentsRepository.add(failed);
      LOG.error("Payment {} failed: {}", id, e.getMessage());
      throw new PaymentFailedException(failed, e);
    }

    PaymentStatus status = result.authorized() ? PaymentStatus.AUTHORIZED : PaymentStatus.DECLINED;
    Payment payment = Payment.from(id, request, status, result.authorizationCode());
    paymentsRepository.add(payment);
    LOG.info("Payment {} processed: status={}, currency={}, amount={}",
        id, status.getName(), payment.currency(), payment.amount());
    return payment;
  }
}
