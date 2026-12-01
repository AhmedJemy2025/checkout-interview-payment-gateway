package com.checkout.payment.gateway.configuration;

import java.net.URI;
import java.time.Duration;
import java.util.Currency;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "payment")
public record PaymentProperties(Set<String> supportedCurrencies, Bank bank) {

  public PaymentProperties {
    if (supportedCurrencies == null || supportedCurrencies.isEmpty()) {
      throw new IllegalArgumentException("payment.supported-currencies must not be empty");
    }
    supportedCurrencies.forEach(PaymentProperties::requireIsoCurrency);
    supportedCurrencies = Set.copyOf(supportedCurrencies);

    if (bank == null) {
      throw new IllegalArgumentException("payment.bank.url must be configured");
    }
  }

  private static void requireIsoCurrency(String code) {
    try {
      if (!Currency.getInstance(code).getCurrencyCode().equals(code)) {
        throw new IllegalArgumentException();
      }
    } catch (IllegalArgumentException | NullPointerException e) {
      throw new IllegalArgumentException(
          "payment.supported-currencies contains an invalid ISO 4217 code: " + code);
    }
  }

  public record Bank(
      URI url,
      @DefaultValue("2s") Duration connectTimeout,
      @DefaultValue("5s") Duration readTimeout) {

    public Bank {
      if (url == null) {
        throw new IllegalArgumentException("payment.bank.url must be configured");
      }
    }
  }
}
