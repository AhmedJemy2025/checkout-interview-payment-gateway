package com.checkout.payment.gateway.client;

public record BankPaymentResult(boolean authorized, String authorizationCode) {
}
