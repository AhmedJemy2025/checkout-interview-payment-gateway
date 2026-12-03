package com.checkout.payment.gateway.validation;

import com.checkout.payment.gateway.model.PaymentRequest;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.List;

public class PaymentRequestConstraintValidator
    implements ConstraintValidator<ValidPaymentRequest, PaymentRequest> {

  private final PaymentRequestValidator validator;

  public PaymentRequestConstraintValidator(PaymentRequestValidator validator) {
    this.validator = validator;
  }

  @Override
  public boolean isValid(PaymentRequest request, ConstraintValidatorContext context) {
    if (request == null) {
      return true;
    }
    List<String> errors = validator.validate(request);
    if (errors.isEmpty()) {
      return true;
    }
    context.disableDefaultConstraintViolation();
    errors.forEach(error -> context
        .buildConstraintViolationWithTemplate(escapeTemplate(error))
        .addConstraintViolation());
    return false;
  }

  // Messages are interpreted as templates ({param}, ${expression}) and can contain request values.
  private static String escapeTemplate(String message) {
    return message.replace("\\", "\\\\")
        .replace("{", "\\{")
        .replace("}", "\\}")
        .replace("$", "\\$");
  }
}
