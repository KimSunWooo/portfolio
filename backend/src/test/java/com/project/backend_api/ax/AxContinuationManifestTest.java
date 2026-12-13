package com.project.backend_api.ax;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;

import static com.project.backend_api.ax.AxTypes.MoneySummary;
import static org.junit.jupiter.api.Assertions.*;

class AxContinuationManifestTest {
    @Test
    void freezesEightDistinctGoalTuplesOutsideAllTwentyPriorCases() throws IOException {
        var fixture = AxContinuationManifest.load();
        assertEquals(20, fixture.paired().goals().size());
        assertEquals(8, fixture.goals().size());
        assertEquals(8, fixture.goals().values().stream().distinct().count());
        assertTrue(Collections.disjoint(fixture.goals().values(), fixture.paired().goals().values()));
        assertEquals("holdout-01", fixture.cases().getFirst().id());
    }

    @Test
    void literalOraclesMatchOriginalOrderRows() throws IOException {
        var fixture = AxContinuationManifest.load();
        for (var sample : fixture.cases()) {
            var rows = fixture.paired().orders().stream()
                    .filter(row -> row.source().equals(sample.goal().source().name()))
                    .filter(row -> {
                        var day = LocalDate.parse(row.purchasedAt().substring(0, 10));
                        return !day.isBefore(sample.goal().from()) && !day.isAfter(sample.goal().to());
                    }).toList();
            var paid = byStatus(rows, "PAID");
            var cancelled = byStatus(rows, "CANCELLED");
            var refunded = byStatus(rows, "REFUNDED");
            assertEquals(new MoneySummary(paid.stream().map(AxPairedSalesManifest.OrderLine::order).distinct().count(),
                            quantity(paid), amount(paid), quantity(cancelled), amount(cancelled),
                            quantity(refunded), amount(refunded)),
                    sample.expected(), sample.id());
        }
    }

    private static List<AxPairedSalesManifest.OrderLine> byStatus(List<AxPairedSalesManifest.OrderLine> rows, String status) {
        return rows.stream().filter(row -> status.equals(row.status())).toList();
    }

    private static long quantity(List<AxPairedSalesManifest.OrderLine> rows) {
        return rows.stream().mapToLong(AxPairedSalesManifest.OrderLine::quantity).sum();
    }

    private static String amount(List<AxPairedSalesManifest.OrderLine> rows) {
        return Long.toString(rows.stream().mapToLong(AxPairedSalesManifest.OrderLine::amount).sum());
    }
}
