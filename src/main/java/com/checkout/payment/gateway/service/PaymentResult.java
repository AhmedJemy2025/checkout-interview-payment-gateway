package com.checkout.payment.gateway.service;

import com.checkout.payment.gateway.model.Payment;

public record PaymentResult(Payment payment, boolean replayed) {
}
