package com.checkout.payment.gateway.validation;

import com.checkout.payment.gateway.configuration.PaymentProperties;
import com.checkout.payment.gateway.model.PaymentRequest;
import java.time.Clock;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class PaymentRequestValidator {

  private static final Pattern DIGITS = Pattern.compile("\\d+");

  private final Set<String> supportedCurrencies;
  private final Clock clock;

  public PaymentRequestValidator(PaymentProperties properties, Clock clock) {
    this.supportedCurrencies = properties.supportedCurrencies();
    this.clock = clock;
  }

  /**
   * Applies the semantic rules. Missing or blank fields are skipped: they are reported by the
   * required-field constraints on {@link PaymentRequest}, which run in the same validation pass.
   */
  public List<String> validate(PaymentRequest request) {
    List<String> errors = new ArrayList<>();
    validateCardNumber(request.cardNumber(), errors);
    validateExpiry(request.expiryMonth(), request.expiryYear(), errors);
    validateCurrency(request.currency(), errors);
    validateAmount(request.amount(), errors);
    validateCvv(request.cvv(), errors);
    return errors;
  }

  private void validateCardNumber(String cardNumber, List<String> errors) {
    if (isBlank(cardNumber)) {
      return;
    }
    if (!DIGITS.matcher(cardNumber).matches()) {
      errors.add("card_number must contain only digits");
    }
    if (cardNumber.length() < 14 || cardNumber.length() > 19) {
      errors.add("card_number must be between 14 and 19 digits");
    }
  }

  private void validateExpiry(Integer month, Integer year, List<String> errors) {
    if (month == null) {
      return;
    }
    if (month < 1 || month > 12) {
      errors.add("expiry_month must be between 1 and 12");
    } else if (year != null && YearMonth.of(year, month).isBefore(YearMonth.now(clock))) {
      errors.add("card has expired");
    }
  }

  private void validateCurrency(String currency, List<String> errors) {
    if (isBlank(currency)) {
      return;
    }
    if (currency.length() != 3) {
      errors.add("currency must be 3 characters");
    } else if (!supportedCurrencies.contains(currency)) {
      errors.add("currency " + currency + " is not supported");
    }
  }

  private void validateAmount(Integer amount, List<String> errors) {
    if (amount != null && amount <= 0) {
      errors.add("amount must be greater than 0");
    }
  }

  private void validateCvv(String cvv, List<String> errors) {
    if (isBlank(cvv)) {
      return;
    }
    if (!DIGITS.matcher(cvv).matches()) {
      errors.add("cvv must contain only digits");
    }
    if (cvv.length() < 3 || cvv.length() > 4) {
      errors.add("cvv must be 3 or 4 digits");
    }
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }
}
