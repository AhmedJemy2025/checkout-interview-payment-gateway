package com.checkout.payment.gateway.validation;

import static org.assertj.core.api.Assertions.assertThat;

import com.checkout.payment.gateway.configuration.PaymentProperties;
import com.checkout.payment.gateway.model.PostPaymentRequest;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PaymentRequestValidatorTest {

  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC);

  private final PaymentRequestValidator validator = new PaymentRequestValidator(
      new PaymentProperties(
          Set.of("USD", "GBP", "EUR"),
          new PaymentProperties.Bank(URI.create("http://localhost:8080"),
              Duration.ofSeconds(2), Duration.ofSeconds(5))),
      FIXED_CLOCK);

  private static PostPaymentRequest valid() {
    return new PostPaymentRequest("2222405343248877", 4, 2028, "GBP", 100, "123");
  }

  @Test
  void acceptsValidRequest() {
    assertThat(validator.validate(valid())).isEmpty();
  }

  @Test
  void reportsEveryMissingField() {
    List<String> errors =
        validator.validate(new PostPaymentRequest(null, null, null, null, null, null));

    assertThat(errors).containsExactlyInAnyOrder(
        "card_number is required",
        "expiry_month is required",
        "expiry_year is required",
        "currency is required",
        "amount is required",
        "cvv is required");
  }

  @Test
  void reportsAllErrorsAtOnce() {
    PostPaymentRequest request =
        new PostPaymentRequest("123", 13, 2028, "JPY", 0, "12");

    assertThat(validator.validate(request)).hasSize(5);
  }

  @Nested
  class CardNumber {

    @ParameterizedTest
    @ValueSource(strings = {"22224053432488", "2222405343248877123"})
    void acceptsLengthBoundaries(String cardNumber) {
      assertThat(validator.validate(withCardNumber(cardNumber))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"2222405343248", "22224053432488771234"})
    void rejectsLengthOutsideBoundaries(String cardNumber) {
      assertThat(validator.validate(withCardNumber(cardNumber)))
          .containsExactly("card_number must be between 14 and 19 digits");
    }

    @ParameterizedTest
    @ValueSource(strings = {"2222-4053-4324-8877", "22224053432488a7", "2222 405343248877"})
    void rejectsNonNumericCharacters(String cardNumber) {
      assertThat(validator.validate(withCardNumber(cardNumber)))
          .contains("card_number must contain only digits");
    }

    @Test
    void rejectsBlank() {
      assertThat(validator.validate(withCardNumber("")))
          .containsExactly("card_number is required");
    }

    private PostPaymentRequest withCardNumber(String cardNumber) {
      return new PostPaymentRequest(cardNumber, 4, 2028, "GBP", 100, "123");
    }
  }

  @Nested
  class Expiry {

    @ParameterizedTest
    @ValueSource(ints = {1, 12})
    void acceptsMonthBoundaries(int month) {
      assertThat(validator.validate(withExpiry(month, 2028))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 13, -1})
    void rejectsMonthOutsideRange(int month) {
      assertThat(validator.validate(withExpiry(month, 2028)))
          .containsExactly("expiry_month must be between 1 and 12");
    }

    @Test
    void acceptsCardExpiringThisMonth() {
      assertThat(validator.validate(withExpiry(6, 2026))).isEmpty();
    }

    @Test
    void rejectsCardThatExpiredLastMonth() {
      assertThat(validator.validate(withExpiry(5, 2026)))
          .containsExactly("card has expired");
    }

    @Test
    void rejectsCardThatExpiredInPastYear() {
      assertThat(validator.validate(withExpiry(12, 2025)))
          .containsExactly("card has expired");
    }

    @Test
    void acceptsEarlierMonthInFutureYear() {
      assertThat(validator.validate(withExpiry(1, 2027))).isEmpty();
    }

    @Test
    void doesNotReportExpiredWhenMonthIsInvalid() {
      assertThat(validator.validate(withExpiry(13, 2020)))
          .containsExactly("expiry_month must be between 1 and 12");
    }

    private PostPaymentRequest withExpiry(int month, int year) {
      return new PostPaymentRequest("2222405343248877", month, year, "GBP", 100, "123");
    }
  }

  @Nested
  class Currency {

    @ParameterizedTest
    @ValueSource(strings = {"USD", "GBP", "EUR"})
    void acceptsSupportedCurrencies(String currency) {
      assertThat(validator.validate(withCurrency(currency))).isEmpty();
    }

    @Test
    void rejectsUnsupportedIsoCurrency() {
      assertThat(validator.validate(withCurrency("JPY")))
          .containsExactly("currency JPY is not supported");
    }

    @Test
    void rejectsLowercaseCurrency() {
      assertThat(validator.validate(withCurrency("gbp")))
          .containsExactly("currency gbp is not supported");
    }

    @ParameterizedTest
    @ValueSource(strings = {"GB", "GBPS"})
    void rejectsWrongLength(String currency) {
      assertThat(validator.validate(withCurrency(currency)))
          .containsExactly("currency must be 3 characters");
    }

    @Test
    void rejectsBlank() {
      assertThat(validator.validate(withCurrency(" ")))
          .containsExactly("currency is required");
    }

    private PostPaymentRequest withCurrency(String currency) {
      return new PostPaymentRequest("2222405343248877", 4, 2028, currency, 100, "123");
    }
  }

  @Nested
  class Amount {

    @ParameterizedTest
    @ValueSource(ints = {1, 1050, Integer.MAX_VALUE})
    void acceptsPositiveAmounts(int amount) {
      assertThat(validator.validate(withAmount(amount))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void rejectsZeroOrNegative(int amount) {
      assertThat(validator.validate(withAmount(amount)))
          .containsExactly("amount must be greater than 0");
    }

    private PostPaymentRequest withAmount(int amount) {
      return new PostPaymentRequest("2222405343248877", 4, 2028, "GBP", amount, "123");
    }
  }

  @Nested
  class Cvv {

    @ParameterizedTest
    @ValueSource(strings = {"123", "1234", "012"})
    void acceptsThreeOrFourDigits(String cvv) {
      assertThat(validator.validate(withCvv(cvv))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"12", "12345"})
    void rejectsWrongLength(String cvv) {
      assertThat(validator.validate(withCvv(cvv)))
          .containsExactly("cvv must be 3 or 4 digits");
    }

    @ParameterizedTest
    @ValueSource(strings = {"12a", "1 23"})
    void rejectsNonNumericCharacters(String cvv) {
      assertThat(validator.validate(withCvv(cvv)))
          .contains("cvv must contain only digits");
    }

    @Test
    void rejectsBlank() {
      assertThat(validator.validate(withCvv("")))
          .containsExactly("cvv is required");
    }

    private PostPaymentRequest withCvv(String cvv) {
      return new PostPaymentRequest("2222405343248877", 4, 2028, "GBP", 100, cvv);
    }
  }
}
