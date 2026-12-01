package com.checkout.payment.gateway.model;

public final class CardNumberMasker {

  private static final int VISIBLE_DIGITS = 4;

  private CardNumberMasker() {
  }

  public static String mask(String cardNumber) {
    if (cardNumber == null) {
      return null;
    }
    if (cardNumber.length() <= VISIBLE_DIGITS) {
      return "***";
    }
    int maskedLength = cardNumber.length() - VISIBLE_DIGITS;
    return "*".repeat(maskedLength) + cardNumber.substring(maskedLength);
  }
}
