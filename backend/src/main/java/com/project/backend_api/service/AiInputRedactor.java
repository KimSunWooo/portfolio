package com.project.backend_api.service;

import java.util.regex.Pattern;

/** Detects credential literals in chat text and masks them in retrieved data and answers. */
final class AiInputRedactor {
    private static final Pattern HEADER = Pattern.compile("(?i)\\b(cookie|set-cookie|authorization)[\"']?\\h*:[^\\r\\n]*");
    private static final Pattern JWT = Pattern.compile("\\beyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\b");
    private static final Pattern PROVIDER_TOKEN = Pattern.compile(
            "\\b(?:sk-|gh[pousr]_|github_pat_|xox[baprs]-)[A-Za-z0-9_-]+\\b");
    private static final Pattern BEARER = Pattern.compile("(?i)\\bbearer\\h+[A-Za-z0-9._~+/=-]+");
    private static final Pattern NATIONAL_ID = Pattern.compile("(?<!\\d)\\d{6}[-\\p{Pd}\\h]*[1-8]\\d{6}(?!\\d)");
    private static final Pattern ASSIGNMENT = Pattern.compile(
            "(?i)(?<![\\p{L}\\p{N}])((?:[a-z][a-z0-9]*[_.-])*"
                    + "(?:password|passwd|pwd|주민등록번호|주민번호|비밀번호|cvc|"
                    + "(?:refresh|access|auth|payment|id)[_-]?token|token|토큰|jwt|payment[_-]?key|"
                    + "api[_-]?key|jwt[_-]?secret|aws[_-]?secret[_-]?access[_-]?key|secret))"
                    + "[\"']?\\h*[:=]\\h*(?:\"(?:\\\\.|[^\"\\\\\\r\\n])*\"|'(?:\\\\.|[^'\\\\\\r\\n])*'|[^\\s,;&]+)"
    );

    private AiInputRedactor() {
    }

    static String redact(String value) {
        if (value == null) return "";
        String masked = HEADER.matcher(value).replaceAll("$1: [REDACTED]");
        masked = JWT.matcher(masked).replaceAll("[REDACTED_JWT]");
        masked = PROVIDER_TOKEN.matcher(masked).replaceAll("[REDACTED_KEY]");
        masked = BEARER.matcher(masked).replaceAll("Bearer [REDACTED]");
        masked = NATIONAL_ID.matcher(masked).replaceAll("[REDACTED_ID]");
        return ASSIGNMENT.matcher(masked).replaceAll("$1=[REDACTED]");
    }
}
