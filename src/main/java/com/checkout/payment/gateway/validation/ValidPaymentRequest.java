package com.checkout.payment.gateway.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Applies the semantic payment rules of {@link PaymentRequestValidator} during {@code @Valid}. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = PaymentRequestConstraintValidator.class)
public @interface ValidPaymentRequest {

  String message() default "invalid payment request";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};
}
