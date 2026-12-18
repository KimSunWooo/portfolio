package com.project.backend_api.ax;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Base64;

@Component
@ConditionalOnProperty(name = "app.ax.enabled", havingValue = "true")
class AxCursor {
    private static final String ALGORITHM = "HmacSHA256";
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();
    private final byte[] key;
    private final AxJson json;

    AxCursor(@Value("${jwt.secret}") String authSigningMaterial, AxJson json) {
        this.key = mac(authSigningMaterial.getBytes(StandardCharsets.UTF_8),
                "portfolio:ax-page-cursor:v1".getBytes(StandardCharsets.UTF_8));
        this.json = json;
    }

    String issue(Scope scope, Key next, LocalDateTime now) {
        byte[] payload = json.write(new Cursor(next, now.plusMinutes(15), scopeHash(scope)))
                .getBytes(StandardCharsets.UTF_8);
        return ENCODER.encodeToString(payload) + "." + ENCODER.encodeToString(mac(key, payload));
    }

    Key verify(String token, Scope scope, LocalDateTime now) {
        try {
            if (token.length() > 800) {
                throw invalid();
            }
            String[] parts = token.split("\\.", -1);
            if (parts.length != 2) {
                throw invalid();
            }
            byte[] payload = DECODER.decode(parts[0]);
            byte[] signature = DECODER.decode(parts[1]);
            if (!ENCODER.encodeToString(payload).equals(parts[0]) || !ENCODER.encodeToString(signature).equals(parts[1])
                    || !MessageDigest.isEqual(signature, mac(key, payload))) {
                throw invalid();
            }
            Cursor decoded = json.read(new String(payload, StandardCharsets.UTF_8), Cursor.class);
            if (!scopeHash(scope).equals(decoded.scopeHash()) || !decoded.expiresAt().isAfter(now)) {
                throw invalid();
            }
            return decoded.next();
        } catch (IllegalArgumentException | tools.jackson.core.JacksonException malformed) {
            throw invalid();
        }
    }

    private String scopeHash(Scope scope) {
        return AxJson.hash(json.write(scope));
    }

    private static byte[] mac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(key, ALGORITHM));
            return mac.doFinal(data);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("AX cursor signing unavailable", failure);
        }
    }

    private static RuntimeException invalid() {
        return AxGoalService.error(HttpStatus.BAD_REQUEST, "INVALID_CURSOR");
    }

    record Scope(long actor, int epoch, String route, String goal, String task, String filters, String order, int limit) {}
    record Key(int attempt, LocalDateTime at, String id) {}
    private record Cursor(Key next, LocalDateTime expiresAt, String scopeHash) {}
}
