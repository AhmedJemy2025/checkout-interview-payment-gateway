package com.checkout.payment.gateway.validation;

import com.checkout.payment.gateway.configuration.PaymentProperties;
import com.checkout.payment.gateway.model.PostPaymentRequest;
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
   * Applies the semantic rules. Required fields must already be present: that is enforced by the
   * constraints on {@link PostPaymentRequest} before the request reaches the service.
   */
  public List<String> validate(PostPaymentRequest request) {
    List<String> errors = new ArrayList<>();
    validateCardNumber(request.cardNumber(), errors);
    validateExpiry(request.expiryMonth(), request.expiryYear(), errors);
    validateCurrency(request.currency(), errors);
    validateAmount(request.amount(), errors);
    validateCvv(request.cvv(), errors);
    return errors;
  }

  private void validateCardNumber(String cardNumber, List<String> errors) {
    if (!DIGITS.matcher(cardNumber).matches()) {
      errors.add("card_number must contain only digits");
    }
    if (cardNumber.length() < 14 || cardNumber.length() > 19) {
      errors.add("card_number must be between 14 and 19 digits");
    }
  }

  private void validateExpiry(int month, int year, List<String> errors) {
    if (month < 1 || month > 12) {
      errors.add("expiry_month must be between 1 and 12");
    } else if (YearMonth.of(year, month).isBefore(YearMonth.now(clock))) {
      errors.add("card has expired");
    }
  }

  private void validateCurrency(String currency, List<String> errors) {
    if (currency.length() != 3) {
      errors.add("currency must be 3 characters");
    } else if (!supportedCurrencies.contains(currency)) {
      errors.add("currency " + currency + " is not supported");
    }
  }

  private void validateAmount(int amount, List<String> errors) {
    if (amount <= 0) {
      errors.add("amount must be greater than 0");
    }
  }

  private void validateCvv(String cvv, List<String> errors) {
    if (!DIGITS.matcher(cvv).matches()) {
      errors.add("cvv must contain only digits");
    }
    if (cvv.length() < 3 || cvv.length() > 4) {
      errors.add("cvv must be 3 or 4 digits");
    }
  }
}
