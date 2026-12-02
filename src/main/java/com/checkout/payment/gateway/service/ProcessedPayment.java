package com.checkout.payment.gateway.service;

import com.checkout.payment.gateway.model.Payment;

public record ProcessedPayment(Payment payment, boolean replayed) {
}
