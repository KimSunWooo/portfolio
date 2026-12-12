package com.project.backend_api.ax.intake;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

public final class AxIntakeMac {
    private static final String ALGORITHM = "HmacSHA256";
    private final SecretKeySpec commandKey;
    private final SecretKeySpec candidateKey;

    public AxIntakeMac(String configuredKey) {
        byte[] material = configuredKey.getBytes(StandardCharsets.UTF_8);
        if (material.length < 32) {
            throw new IllegalArgumentException("AX intake signing material must be at least 32 bytes");
        }
        var master = new SecretKeySpec(material, ALGORITHM);
        commandKey = new SecretKeySpec(sign(master, "portfolio:ax-intake-command:v1"), ALGORITHM);
        candidateKey = new SecretKeySpec(sign(master, "portfolio:ax-intake-candidate:v1"), ALGORITHM);
    }

    public String command(String domain, String payload) {
        return HexFormat.of().formatHex(sign(commandKey, domain + "\n" + payload));
    }

    public String candidate(String canonicalPayload) {
        return HexFormat.of().formatHex(sign(candidateKey, canonicalPayload));
    }

    public static boolean equal(String left, String right) {
        return left != null && right != null && MessageDigest.isEqual(
                left.getBytes(StandardCharsets.US_ASCII), right.getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] sign(SecretKeySpec key, String text) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return mac.doFinal(text.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("AX intake signing unavailable", failure);
        }
    }
}
