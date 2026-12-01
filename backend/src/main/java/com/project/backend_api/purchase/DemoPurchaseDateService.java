package com.project.backend_api.purchase;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;

@Service
public class DemoPurchaseDateService {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Autowired
    public DemoPurchaseDateService(JdbcTemplate jdbc) {
        this(jdbc, Clock.system(PurchaseAnalyticsService.SEOUL));
    }

    DemoPurchaseDateService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional
    public RebuildResult rebuildCurrentMonth() {
        LocalDate today = LocalDate.now(clock);
        LocalDateTime start = YearMonth.from(today).atDay(1).atStartOfDay();
        LocalDateTime end = start.plusMonths(1);
        int total = jdbc.queryForObject("SELECT COUNT(*) FROM purchase_orders WHERE record_source = 'DEMO'", Integer.class);
        List<PurchaseDate> old = jdbc.query("""
                SELECT order_key, purchased_at FROM purchase_orders
                WHERE record_source = 'DEMO' AND (purchased_at < ? OR purchased_at >= ?)
                ORDER BY order_key FOR UPDATE
                """, (rs, rowNum) -> new PurchaseDate(rs.getString(1), rs.getTimestamp(2).toLocalDateTime()), start, end);
        if (old.isEmpty()) {
            return new RebuildResult(YearMonth.from(today).toString(), total, 0, total > 0);
        }
        int[] updated = jdbc.batchUpdate("""
                UPDATE purchase_orders SET purchased_at = ?
                WHERE order_key = ? AND record_source = 'DEMO'
                """, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int index) throws SQLException {
                PurchaseDate row = old.get(index);
                ps.setTimestamp(1, Timestamp.valueOf(shift(row, today)));
                ps.setString(2, row.key());
            }

            @Override
            public int getBatchSize() {
                return old.size();
            }
        });
        return new RebuildResult(YearMonth.from(today).toString(), total,
                Arrays.stream(updated).map(count -> count == Statement.SUCCESS_NO_INFO ? 1 : count).sum(), false);
    }

    static LocalDateTime shift(PurchaseDate row, LocalDate today) {
        int day = 1 + Math.floorMod(row.key().hashCode(), today.getDayOfMonth());
        int hour = Math.floorMod((row.key() + ":hour").hashCode(), 24);
        LocalDateTime previous = row.purchasedAt();
        return LocalDateTime.of(today.getYear(), today.getMonthValue(), day, hour,
                previous.getMinute(), previous.getSecond(), previous.getNano());
    }

    record PurchaseDate(String key, LocalDateTime purchasedAt) {
    }

    public record RebuildResult(String month, int totalDemoOrders, int updatedOrders, boolean alreadyCurrentMonth) {
    }
}
