package com.checkout.payment.gateway.model;

import com.checkout.payment.gateway.enums.PaymentStatus;
import java.util.UUID;

public record FailedPaymentResponse(UUID id, PaymentStatus status, String message) {
}
