package com.project.backend_api.ax.intake;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Pattern;

public final class AxIntakeSyntax {
    private static final Pattern SENSITIVE = Pattern.compile(
            "(?iu)(?:[\\p{L}0-9._%+-]+@[\\p{L}0-9.-]+\\.[\\p{L}]{2,}|"
                    + "(?<!\\d)(?:\\+?82[- ]?)?01[016789][- .]?\\d{3,4}[- .]?\\d{4}(?!\\d)|"
                    + "(?<!\\d)\\d{6}[- ]?[1-8]\\d{6}(?!\\d)|"
                    + "(?<!\\d)(?:\\d[- ]?){13,19}(?!\\d)|"
                    + "(?:비밀번호|패스워드|개인키|주민등록번호|전화번호|이메일|토큰|password|passwd|"
                    + "secret|api[ _-]?key|bearer|private[ _-]?key|-----begin|sk-[a-z0-9_-]+))");
    private static final Pattern DATE_TOKEN = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})(?: *(부터|까지))?");
    private static final Pattern PART = Pattern.compile(
            "(?iu)\\G *(?:(지난 ?주|이번 ?주)(?:의)?|"
                    + "(\\d{4}-\\d{2}-\\d{2}(?: *(?:부터|까지))?)|"
                    + "(LIVE|DEMO|시연용 구매 기록|실제 구매 기록|데모|샘플|실데이터|운영|실제|개인|외부|ALL|전체)"
                    + "(?: 데이터)?(?:로|에서|의)?|"
                    + "(매출(?:액)?|판매 실적|sales)(?:을|를|의)?|"
                    + "(?:(?:보고|집계|요약|정리|작성)(?:해(?:줘|주세요)?)?|보고서|(?:알려|보여)(?:줘|주세요)?|"
                    + "주세요|줘요|줘|해줘|해주세요|만들어|부탁합니다|부탁해|report|summary)(?:를|을)?|[.?!])"
                    + "(?= |$|[~.?!])|\\G *~(?= *\\d)");
    private static final Pattern SPACE = Pattern.compile("\\p{Zs}+");

    private AxIntakeSyntax() {}

    public static String normalize(String raw) {
        if (raw == null || raw.isEmpty() || raw.getBytes(StandardCharsets.UTF_8).length > 2048
                || raw.codePointCount(0, raw.length()) > 500
                || raw.codePoints().anyMatch(AxIntakeSyntax::prohibitedCodePoint)) {
            throw new IllegalArgumentException("INVALID_INTAKE_TEXT");
        }
        String clean = SPACE.matcher(Normalizer.normalize(raw, Normalizer.Form.NFC)).replaceAll(" ").strip();
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("INVALID_INTAKE_TEXT");
        }
        if (SENSITIVE.matcher(clean).find()) {
            throw new IllegalArgumentException("SENSITIVE_INPUT");
        }
        return clean;
    }

    private static boolean prohibitedCodePoint(int value) {
        return switch (Character.getType(value)) {
            case Character.CONTROL, Character.FORMAT, Character.SURROGATE,
                 Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> true;
            default -> false;
        };
    }

    public static Parsed parse(String text, LocalDate anchor, int sourceScope) {
        var matcher = PART.matcher(text);
        var dates = new ArrayList<DateToken>();
        String relative = null;
        String source = null;
        int explicitScope = 0;
        boolean sales = false;
        boolean denied = false;
        int end = 0;
        while (matcher.find()) {
            end = matcher.end();
            if (matcher.group(1) != null) {
                String token = matcher.group(1).replace(" ", "");
                relative = relative == null || relative.equals(token) ? token : "";
            } else if (matcher.group(2) != null) {
                dates.add(dateToken(matcher.group(2)));
            } else if (matcher.group(3) != null) {
                String name = matcher.group(3).toUpperCase(Locale.ROOT);
                int bit = switch (name) {
                    case "LIVE", "실데이터", "운영", "실제", "실제 구매 기록" -> 1;
                    case "DEMO", "데모", "샘플", "시연용 구매 기록" -> 2;
                    default -> 0;
                };
                denied |= bit == 0 || (sourceScope & bit) == 0;
                explicitScope |= bit;
            } else if (matcher.group(4) != null) {
                sales = true;
            }
        }
        if (!sales || end != text.length()) {
            return Parsed.reject("UNSUPPORTED_INTENT");
        }
        if (denied) {
            return Parsed.reject("SCOPE_DENIED");
        }
        int available = explicitScope == 0 ? sourceScope : explicitScope;
        if (available == 1 || available == 2) {
            source = available == 1 ? "LIVE" : "DEMO";
        }

        LocalDate from = null;
        LocalDate to = null;
        if (relative != null && !relative.isEmpty() && dates.isEmpty()) {
            LocalDate monday = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            if (relative.equals("지난주")) {
                from = monday.minusWeeks(1);
                to = monday.minusDays(1);
            } else {
                from = monday;
                to = anchor;
            }
        } else if (relative == null && dates.size() == 2 && !"까지".equals(dates.getFirst().suffix())
                && !"부터".equals(dates.getLast().suffix())) {
            from = dates.getFirst().day();
            to = dates.getLast().day();
        } else if (relative == null && dates.size() == 1) {
            DateToken date = dates.getFirst();
            if ("부터".equals(date.suffix())) {
                from = date.day();
            } else if ("까지".equals(date.suffix())) {
                to = date.day();
            }
        }
        return new Parsed(from, to, source, null);
    }

    private static DateToken dateToken(String value) {
        var matcher = DATE_TOKEN.matcher(value);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("INVALID_SALES_PARAMETERS");
        }
        try {
            return new DateToken(LocalDate.parse(matcher.group(1)), matcher.group(2));
        } catch (DateTimeParseException failure) {
            throw new IllegalArgumentException("INVALID_SALES_PARAMETERS");
        }
    }

    public record Parsed(LocalDate from, LocalDate to, String source, String errorCode) {
        static Parsed reject(String code) {
            return new Parsed(null, null, null, code);
        }
    }

    private record DateToken(LocalDate day, String suffix) {}
}
