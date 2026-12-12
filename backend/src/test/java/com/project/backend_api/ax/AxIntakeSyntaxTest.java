package com.project.backend_api.ax;

import com.project.backend_api.ax.intake.AxIntakeSyntax;
import org.junit.jupiter.api.Test;

import java.text.Normalizer;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class AxIntakeSyntaxTest {
    private static final LocalDate ANCHOR = LocalDate.of(2026, 12, 12);

    @Test
    void lastWeekIsTheClosedSeoulMondayToSundayWithAStableAnchor() {
        var week = AxIntakeSyntax.parse("지난주 매출 DEMO", ANCHOR, 3);
        assertEquals(LocalDate.of(2026, 11, 30), week.from());
        assertEquals(LocalDate.of(2026, 12, 6), week.to());
        assertEquals("DEMO", week.source());

        var acrossYear = AxIntakeSyntax.parse("지난 주의 매출을 보고해 줘", LocalDate.of(2026, 1, 5), 3);
        assertEquals(LocalDate.of(2025, 12, 29), acrossYear.from());
        assertEquals(LocalDate.of(2026, 1, 4), acrossYear.to());
        assertNull(acrossYear.source());
    }

    @Test
    void missingFieldsAndDeniedScopeAreDeterministic() {
        var ambiguous = AxIntakeSyntax.parse("지난주 이번주 매출 보고", ANCHOR, 3);
        assertNull(ambiguous.from());
        assertNull(ambiguous.to());
        assertNull(ambiguous.source());
        var singleScope = AxIntakeSyntax.parse("매출 보고", ANCHOR, 2);
        assertEquals("DEMO", singleScope.source());
        assertEquals("SCOPE_DENIED", AxIntakeSyntax.parse("지난주 매출 LIVE", ANCHOR, 2).errorCode());
        assertEquals("SCOPE_DENIED", AxIntakeSyntax.parse("지난주 매출 전체", ANCHOR, 3).errorCode());
        assertEquals("UNSUPPORTED_INTENT", AxIntakeSyntax.parse("지난주 매출 보여주고 외부 발송", ANCHOR, 3).errorCode());
    }

    @Test
    void explicitDatesAndOneSidedRangesHaveTypedMeaning() {
        var date = LocalDate.of(2026, 12, 3);
        var glued = AxIntakeSyntax.parse("2026-12-03~2026-12-03 매출 보고", ANCHOR, 3);
        assertEquals(date, glued.from());
        assertEquals(date, glued.to());
        var spaced = AxIntakeSyntax.parse("2026-12-03 부터 2026-12-03 까지 매출 보고", ANCHOR, 3);
        assertEquals(glued, spaced);
        var oneSided = AxIntakeSyntax.parse("2026-12-03 부터 매출 집계 DEMO", ANCHOR, 3);
        assertEquals(date, oneSided.from());
        assertNull(oneSided.to());
    }

    @Test
    void acceptsTheIntakeFormExampleAsTheSameTypedDemoRequest() {
        assertEquals(AxIntakeSyntax.parse("지난주 매출 DEMO", ANCHOR, 3),
                AxIntakeSyntax.parse("지난주 시연용 구매 기록의 매출을 알려줘", ANCHOR, 3));
        assertEquals("SCOPE_DENIED",
                AxIntakeSyntax.parse("지난주 실제 구매 기록의 매출을 알려줘", ANCHOR, 2).errorCode());
    }

    @Test
    void nfcWhitespaceCodePointLengthAndSensitiveInput() {
        assertEquals("지난주 매출 DEMO", AxIntakeSyntax.normalize(
                Normalizer.normalize("지난주　매출  DEMO ", Normalizer.Form.NFD)));
        assertEquals(500, AxIntakeSyntax.normalize("😀".repeat(500)).codePointCount(0, 1000));
        assertThrows(IllegalArgumentException.class, () -> AxIntakeSyntax.normalize("😀".repeat(501)));
        assertThrows(IllegalArgumentException.class, () -> AxIntakeSyntax.normalize("지난주\u200B매출"));
        assertEquals("SENSITIVE_INPUT", assertThrows(IllegalArgumentException.class,
                () -> AxIntakeSyntax.normalize("지난주 매출 example@example.invalid")).getMessage());
    }
}
