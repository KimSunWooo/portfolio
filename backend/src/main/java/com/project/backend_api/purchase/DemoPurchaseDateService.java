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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Service
public class DemoPurchaseDateService {
    private static final int WINDOW_DAYS = 365;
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

    /**
     * Redistribute only synthetic DEMO purchases over the last 365 Seoul calendar days.
     * The stable order key selects a day and hour, so another click on the same day is a no-op.
     * User-confirmed DEMO orders have already deducted stock and retain their original dates.
     */
    @Transactional
    public RebuildResult rebuildLastYear() {
        LocalDate today = LocalDate.now(clock);
        LocalDate from = today.minusDays(WINDOW_DAYS - 1L);
        int total = jdbc.queryForObject("SELECT COUNT(*) FROM purchase_orders WHERE record_source = 'DEMO'", Integer.class);
        List<PurchaseDate> seeds = jdbc.query("""
                SELECT order_key, purchased_at FROM purchase_orders
                WHERE record_source = 'DEMO'
                  AND (seed_batch_id IS NOT NULL OR order_key LIKE 'demo-purchase-%')
                ORDER BY order_key FOR UPDATE
                """, (rs, rowNum) -> new PurchaseDate(rs.getString(1), rs.getTimestamp(2).toLocalDateTime()));
        List<PurchaseDate> changed = new ArrayList<>();
        for (PurchaseDate seed : seeds) {
            if (!seed.purchasedAt().equals(distributedAt(seed.orderKey(), today))) {
                changed.add(seed);
            }
        }
        if (changed.isEmpty()) {
            return new RebuildResult(from.toString(), today.toString(), total, seeds.size(), 0, !seeds.isEmpty());
        }
        int[] updated = jdbc.batchUpdate("""
                UPDATE purchase_orders SET purchased_at = ?
                WHERE order_key = ? AND record_source = 'DEMO'
                """, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int index) throws SQLException {
                PurchaseDate seed = changed.get(index);
                ps.setTimestamp(1, Timestamp.valueOf(distributedAt(seed.orderKey(), today)));
                ps.setString(2, seed.orderKey());
            }

            @Override
            public int getBatchSize() {
                return changed.size();
            }
        });
        return new RebuildResult(from.toString(), today.toString(), total, seeds.size(),
                Arrays.stream(updated).map(count -> count == Statement.SUCCESS_NO_INFO ? 1 : count).sum(), false);
    }

    static LocalDateTime distributedAt(String orderKey, LocalDate today) {
        int offset = Math.floorMod(mixedHash(orderKey), WINDOW_DAYS);
        LocalDate day = today.minusDays(WINDOW_DAYS - 1L - offset);
        // Today's orders must not be assigned a future time. Midnight is valid for any click time.
        int hour = day.equals(today) ? 0 : Math.floorMod(mixedHash(orderKey + ":hour"), 24);
        return day.atTime(hour, 0);
    }

    private static int mixedHash(String value) {
        int hash = value.hashCode();
        hash ^= hash >>> 16;
        hash *= 0x7feb352d;
        hash ^= hash >>> 15;
        hash *= 0x846ca68b;
        return hash ^ (hash >>> 16);
    }

    record PurchaseDate(String orderKey, LocalDateTime purchasedAt) {
    }

    public record RebuildResult(String from, String to, int totalDemoOrders, int eligibleOrders,
                                int updatedOrders, boolean alreadyDistributed) {
    }
}
