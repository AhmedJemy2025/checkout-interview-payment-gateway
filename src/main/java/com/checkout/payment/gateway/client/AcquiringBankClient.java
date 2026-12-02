package com.checkout.payment.gateway.client;

import com.checkout.payment.gateway.model.PostPaymentRequest;

public interface AcquiringBankClient {

  /**
   * Requests authorization for an already validated payment.
   *
   * @throws com.checkout.payment.gateway.exception.BankUnavailableException if the bank cannot
   *     be reached, fails to process the request or returns an empty or unreadable response; the
   *     payment outcome is then unknown
   */
  BankPaymentResult authorize(PostPaymentRequest request);
}
