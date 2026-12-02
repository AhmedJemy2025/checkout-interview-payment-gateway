package com.checkout.payment.gateway.client;

import com.checkout.payment.gateway.configuration.PaymentProperties;
import com.checkout.payment.gateway.exception.BankUnavailableException;
import com.checkout.payment.gateway.model.PostPaymentRequest;
import java.net.URI;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

@Component
public class BankSimulatorClient implements AcquiringBankClient {

  private final RestTemplate restTemplate;
  private final URI paymentsUri;

  public BankSimulatorClient(RestTemplate restTemplate, PaymentProperties properties) {
    this.restTemplate = restTemplate;
    this.paymentsUri = properties.bank().url().resolve("/payments");
  }

  @Override
  public BankPaymentResult authorize(PostPaymentRequest request) {
    try {
      BankPaymentResponse response = restTemplate.postForObject(
          paymentsUri, BankPaymentRequest.from(request), BankPaymentResponse.class);
      if (response == null) {
        throw new BankUnavailableException("Acquiring bank returned an empty response", null);
      }
      return new BankPaymentResult(response.authorized(), response.authorizationCode());
    } catch (HttpServerErrorException e) {
      throw new BankUnavailableException("Acquiring bank returned " + e.getStatusCode(), e);
    } catch (ResourceAccessException e) {
      throw new BankUnavailableException("Acquiring bank could not be reached", e);
    } catch (HttpClientErrorException e) {
      throw new IllegalStateException(
          "Acquiring bank rejected the request with " + e.getStatusCode(), e);
    } catch (RestClientException e) {
      throw new BankUnavailableException("Acquiring bank returned an unreadable response", e);
    }
  }
}
