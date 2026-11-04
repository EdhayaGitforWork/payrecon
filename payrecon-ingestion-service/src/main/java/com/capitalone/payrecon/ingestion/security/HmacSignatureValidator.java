package com.capitalone.payrecon.ingestion.security;

import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Validates HMAC-SHA256 signatures from payment providers (Stripe, Adyen, ACH).
 * Uses constant-time comparison to prevent timing attacks.
 */
@Component
public class HmacSignatureValidator {

    private static final String HMAC_SHA256 = "HmacSHA256";

    public boolean isValidSignature(String payload, String headerSignature, String secretKey) {
        if (payload == null || headerSignature == null || secretKey == null) {
            return false;
        }
        try {
            Mac hmac = Mac.getInstance(HMAC_SHA256);
            SecretKeySpec secretKeySpec = new SecretKeySpec(secretKey.getBytes(StandardCharsets.UTF_8), HMAC_SHA256);
            hmac.init(secretKeySpec);
            byte[] hash = hmac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            String expectedSignature = bytesToHex(hash);

            // Constant-time equals to resist timing side-channel attacks
            return MessageDigest.isEqual(
                expectedSignature.getBytes(StandardCharsets.UTF_8),
                headerSignature.getBytes(StandardCharsets.UTF_8)
            );
        } catch (Exception e) {
            return false;
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
