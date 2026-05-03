package com.ecommerce.backend.security;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.stereotype.Service;

import com.ecommerce.backend.Entity.User;

@Service
public class JwtService {
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder URL_DECODER = Base64.getUrlDecoder();
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final byte[] secretKey;
    private final long expirationMs;

    public JwtService(
        @Value("${jwt.secret}") String secret,
        @Value("${jwt.expiration-ms}") long expirationMs
    ) {
        this.secretKey = secret.getBytes(StandardCharsets.UTF_8);
        this.expirationMs = expirationMs;
    }

    public String generateToken(User user) {
        long issuedAtMillis = System.currentTimeMillis();
        long expirationMillis = issuedAtMillis + expirationMs;

        Map<String, Object> header = Map.of(
            "alg", "HS256",
            "typ", "JWT"
        );

        String headerPart = encodeJson(header);
        String payloadPart = encodeJson(String.format(
            "{\"sub\":\"%s\",\"userId\":%d,\"roleType\":\"%s\",\"iat\":%d,\"exp\":%d}",
            escape(user.getEmail()),
            user.getUserId(),
            escape(user.getRoleType() == null ? "" : user.getRoleType().name()),
            issuedAtMillis / 1000,
            expirationMillis / 1000
        ));
        String signature = sign(headerPart + "." + payloadPart);

        return headerPart + "." + payloadPart + "." + signature;
    }

    public AuthenticatedUser parseToken(String token) {
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new IllegalArgumentException("Invalid JWT format");
        }

        String unsignedToken = parts[0] + "." + parts[1];
        String expectedSignature = sign(unsignedToken);
        if (!constantTimeEquals(expectedSignature, parts[2])) {
            throw new IllegalArgumentException("Invalid JWT signature");
        }

        Map<String, Object> payload = decodePayload(parts[1]);
        long expirationSeconds = getLongClaim(payload, "exp");
        if (Instant.now().getEpochSecond() >= expirationSeconds) {
            throw new IllegalArgumentException("JWT has expired");
        }

        long userId = getLongClaim(payload, "userId");
        Object subject = payload.get("sub");
        Object roleType = payload.get("roleType");
        if (userId <= 0) {
            throw new IllegalArgumentException("Invalid JWT user id");
        }
        if (subject == null || String.valueOf(subject).isBlank()) {
            throw new IllegalArgumentException("Invalid JWT subject");
        }
        if (roleType == null || String.valueOf(roleType).isBlank()) {
            throw new IllegalArgumentException("Invalid JWT role");
        }

        return new AuthenticatedUser(
            userId,
            String.valueOf(subject),
            String.valueOf(roleType)
        );
    }

    public long getExpirationMs() {
        return expirationMs;
    }

    private Map<String, Object> decodePayload(String payloadPart) {
        try {
            byte[] decoded = URL_DECODER.decode(payloadPart);
            String json = new String(decoded, StandardCharsets.UTF_8);
            return JsonParserFactory.getJsonParser().parseMap(json);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid JWT payload", ex);
        }
    }

    private String encodeJson(Map<String, Object> content) {
        return encodeJson(String.format(
            "{\"alg\":\"%s\",\"typ\":\"%s\"}",
            escape(String.valueOf(content.get("alg"))),
            escape(String.valueOf(content.get("typ")))
        ));
    }

    private String encodeJson(String json) {
        return URL_ENCODER.encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    private String sign(String value) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secretKey, HMAC_ALGORITHM));
            return URL_ENCODER.encodeToString(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign JWT", ex);
        }
    }

    private long getLongClaim(Map<String, Object> payload, String claimName) {
        Object value = payload.get(claimName);
        if (value instanceof Number number) {
            return number.longValue();
        }

        return Long.parseLong(String.valueOf(value));
    }

    private boolean constantTimeEquals(String left, String right) {
        if (left.length() != right.length()) {
            return false;
        }

        int result = 0;
        for (int i = 0; i < left.length(); i++) {
            result |= left.charAt(i) ^ right.charAt(i);
        }
        return result == 0;
    }

    private String escape(String value) {
        return value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"");
    }
}
