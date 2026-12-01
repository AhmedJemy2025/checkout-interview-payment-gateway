package com.checkout.payment.gateway.configuration;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class PaymentPropertiesTest {

  private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
      .withUserConfiguration(TestConfig.class)
      .withPropertyValues("payment.bank.url=http://localhost:8080");

  @Test
  void bindsSupportedCurrencies() {
    contextRunner
        .withPropertyValues("payment.supported-currencies=USD,GBP,EUR")
        .run(context -> assertThat(context.getBean(PaymentProperties.class).supportedCurrencies())
            .containsExactlyInAnyOrder("USD", "GBP", "EUR"));
  }

  @Test
  void bindsBankSettings() {
    contextRunner
        .withPropertyValues(
            "payment.supported-currencies=USD",
            "payment.bank.connect-timeout=1s",
            "payment.bank.read-timeout=3s")
        .run(context -> {
          PaymentProperties.Bank bank = context.getBean(PaymentProperties.class).bank();
          assertThat(bank.url()).isEqualTo(URI.create("http://localhost:8080"));
          assertThat(bank.connectTimeout()).isEqualTo(Duration.ofSeconds(1));
          assertThat(bank.readTimeout()).isEqualTo(Duration.ofSeconds(3));
        });
  }

  @Test
  void appliesDefaultBankTimeouts() {
    contextRunner
        .withPropertyValues("payment.supported-currencies=USD")
        .run(context -> {
          PaymentProperties.Bank bank = context.getBean(PaymentProperties.class).bank();
          assertThat(bank.connectTimeout()).isEqualTo(Duration.ofSeconds(2));
          assertThat(bank.readTimeout()).isEqualTo(Duration.ofSeconds(5));
        });
  }

  @Test
  void failsStartupForUnknownCurrencyCode() {
    contextRunner
        .withPropertyValues("payment.supported-currencies=USD,GPB")
        .run(context -> assertThat(context).hasFailed()
            .getFailure().rootCause().hasMessageContaining("GPB"));
  }

  @Test
  void failsStartupForLowercaseCurrencyCode() {
    contextRunner
        .withPropertyValues("payment.supported-currencies=usd")
        .run(context -> assertThat(context).hasFailed()
            .getFailure().rootCause().hasMessageContaining("usd"));
  }

  @Test
  void failsStartupWhenNoCurrenciesConfigured() {
    contextRunner
        .run(context -> assertThat(context).hasFailed()
            .getFailure().rootCause().hasMessageContaining("supported-currencies"));
  }

  @Test
  void failsStartupWhenBankUrlMissing() {
    new ApplicationContextRunner()
        .withUserConfiguration(TestConfig.class)
        .withPropertyValues("payment.supported-currencies=USD")
        .run(context -> assertThat(context).hasFailed()
            .getFailure().rootCause().hasMessageContaining("bank.url"));
  }

  @Test
  void supportedCurrenciesCannotBeModified() {
    contextRunner
        .withPropertyValues("payment.supported-currencies=USD")
        .run(context -> assertThat(context.getBean(PaymentProperties.class).supportedCurrencies())
            .isUnmodifiable());
  }

  @Configuration
  @EnableConfigurationProperties(PaymentProperties.class)
  static class TestConfig {
  }
}
