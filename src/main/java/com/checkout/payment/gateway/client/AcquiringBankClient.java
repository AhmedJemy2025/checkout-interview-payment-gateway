package com.checkout.payment.gateway.client;

import com.checkout.payment.gateway.model.PostPaymentRequest;

public interface AcquiringBankClient {

  /**
   * Requests authorization for an already validated payment.
   *
   * @throws com.checkout.payment.gateway.exception.BankUnavailableException if the bank cannot
   *     be reached or fails to process the request; the payment outcome is then unknown
   */
  BankPaymentResult authorize(PostPaymentRequest request);
}
