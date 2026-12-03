package com.checkout.payment.gateway.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.checkout.payment.gateway.model.PaymentRequest;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorFactory;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.List;
import org.junit.jupiter.api.Test;

class PaymentRequestConstraintValidatorTest {

  private static final PaymentRequest REQUEST =
      new PaymentRequest("2222405343248877", 4, 2028, "GBP", 100, "123");

  private final PaymentRequestValidator paymentRules = mock(PaymentRequestValidator.class);
  private final Validator validator = Validation.byDefaultProvider().configure()
      .constraintValidatorFactory(new ConstraintValidatorFactory() {
        @Override
        @SuppressWarnings("unchecked")
        public <T extends ConstraintValidator<?, ?>> T getInstance(Class<T> key) {
          if (key == PaymentRequestConstraintValidator.class) {
            return (T) new PaymentRequestConstraintValidator(paymentRules);
          }
          try {
            return key.getDeclaredConstructor().newInstance();
          } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
          }
        }

        @Override
        public void releaseInstance(ConstraintValidator<?, ?> instance) {
        }
      })
      .buildValidatorFactory().getValidator();

  @Test
  void acceptsRequestWithoutSemanticErrors() {
    when(paymentRules.validate(any())).thenReturn(List.of());

    assertThat(validator.validate(REQUEST)).isEmpty();
  }

  @Test
  void reportsEachSemanticErrorAsItsOwnViolation() {
    when(paymentRules.validate(any()))
        .thenReturn(List.of("card has expired", "currency JPY is not supported"));

    assertThat(messages()).containsExactlyInAnyOrder(
        "card has expired", "currency JPY is not supported");
  }

  @Test
  void doesNotInterpretTemplateSyntaxInMessages() {
    String message = "currency {jakarta.validation.constraints.NotNull.message} ${1+1} \\ x";
    when(paymentRules.validate(any())).thenReturn(List.of(message));

    assertThat(messages()).containsExactly(message);
  }

  private List<String> messages() {
    return validator.validate(REQUEST).stream().map(ConstraintViolation::getMessage).toList();
  }
}
