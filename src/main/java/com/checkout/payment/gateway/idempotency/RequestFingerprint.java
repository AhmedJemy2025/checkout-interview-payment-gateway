package com.checkout.payment.gateway.idempotency;

import com.checkout.payment.gateway.model.PostPaymentRequest;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Keyed hash of a payment request, used to detect an idempotency key reused with a different
 * request. A plain hash of a card number can be brute-forced, so an HMAC is used with a random
 * key that lives only in memory, matching the lifetime of the in-memory idempotency store. The
 * CVV is excluded because it must not be stored in any form.
 */
@Component
public class RequestFingerprint {

  private static final String ALGORITHM = "HmacSHA256";

  private final SecretKeySpec key;

  public RequestFingerprint() {
    byte[] secret = new byte[32];
    new SecureRandom().nextBytes(secret);
    this.key = new SecretKeySpec(secret, ALGORITHM);
  }

  public String of(PostPaymentRequest request) {
    String canonical = String.join("|",
        String.valueOf(request.cardNumber()),
        String.valueOf(request.expiryMonth()),
        String.valueOf(request.expiryYear()),
        String.valueOf(request.currency()),
        String.valueOf(request.amount()));
    try {
      Mac mac = Mac.getInstance(ALGORITHM);
      mac.init(key);
      return HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("HmacSHA256 is unavailable", e);
    }
  }
}
