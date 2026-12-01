package com.project.backend_api.service;

import java.util.regex.Pattern;

/** Best-effort masking before user text or stored posts leave the backend. */
final class AiInputRedactor {
    private static final Pattern HEADER = Pattern.compile("(?im)^[ \\t]*(cookie|set-cookie|authorization)\\s*:[^\\r\\n]*");
    private static final Pattern JWT = Pattern.compile("\\beyJ[A-Za-z0-9_-]+\\.eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\b");
    private static final Pattern OPENAI_KEY = Pattern.compile("\\bsk-[A-Za-z0-9_-]+\\b");
    private static final Pattern ASSIGNMENT = Pattern.compile(
            "(?i)\\b(openai_api_key|jwt_secret|aws_secret_access_key|refresh[_-]?token|access[_-]?token|password|passwd|api[_-]?key|secret)\\s*[:=]\\s*[^\\s,;&]+"
    );

    private AiInputRedactor() {
    }

    static String redact(String value) {
        if (value == null) return "";
        String masked = HEADER.matcher(value).replaceAll("$1: [REDACTED]");
        masked = JWT.matcher(masked).replaceAll("[REDACTED_JWT]");
        masked = OPENAI_KEY.matcher(masked).replaceAll("[REDACTED_KEY]");
        return ASSIGNMENT.matcher(masked).replaceAll("$1=[REDACTED]");
    }
}
