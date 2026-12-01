package com.project.backend_api.purchase;

import com.project.backend_api.service.ProductListCache;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class DemoPurchaseDateService {
    private static final int WINDOW_DAYS = 365;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ProductListCache productListCache;

    @Autowired
    public DemoPurchaseDateService(JdbcTemplate jdbc, @Nullable ProductListCache productListCache) {
        this(jdbc, Clock.system(PurchaseAnalyticsService.SEOUL), productListCache);
    }

    public DemoPurchaseDateService(JdbcTemplate jdbc) {
        this(jdbc, Clock.system(PurchaseAnalyticsService.SEOUL), null);
    }

    DemoPurchaseDateService(JdbcTemplate jdbc, Clock clock) {
        this(jdbc, clock, null);
    }

    DemoPurchaseDateService(JdbcTemplate jdbc, Clock clock, @Nullable ProductListCache productListCache) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.productListCache = productListCache;
    }

    /**
     * Redistribute only synthetic DEMO purchases over the last 365 Seoul calendar days.
     * The stable order key selects a day and hour, so another click on the same day is a no-op.
     * User-confirmed DEMO orders retain their dates. Explicit reconstruction replaces the
     * SALE catalog's demonstration stock from the paid order facts; it never decrements
     * the existing DB stock, so repeating it cannot double-apply sales.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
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
        int datesUpdated = 0;
        if (!changed.isEmpty()) {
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
            datesUpdated = Arrays.stream(updated).map(count -> count == Statement.SUCCESS_NO_INFO ? 1 : count).sum();
        }
        // No synthetic purchase facts means that this button has nothing to reconstruct.
        if (seeds.isEmpty()) {
            return new RebuildResult(from.toString(), today.toString(), total, 0, 0, 0, false);
        }
        int stocksUpdated = synchronizeStocks(today);
        return new RebuildResult(from.toString(), today.toString(), total, seeds.size(),
                datesUpdated, stocksUpdated, datesUpdated == 0 && stocksUpdated == 0);
    }

    /** Reset only SALE products. All paid sales in the rolling year contribute once. */
    private int synchronizeStocks(LocalDate today) {
        List<Integer> products = jdbc.queryForList(
                "SELECT id FROM products WHERE status = 'SALE' ORDER BY id FOR UPDATE", Integer.class);
        // Read after acquiring the stock locks so a checkout that released them is included.
        Map<Integer, Long> sold = new HashMap<>();
        jdbc.query("""
                SELECT l.product_id, SUM(l.quantity) AS sold_qty
                FROM purchase_orders o JOIN purchase_lines l ON l.order_key = o.order_key
                WHERE l.line_status = 'PAID' AND l.product_id IS NOT NULL
                  AND o.purchased_at >= ? AND o.purchased_at < ?
                GROUP BY l.product_id
                """, rs -> {
                    sold.put(rs.getInt("product_id"), rs.getLong("sold_qty"));
                },
                today.minusDays(WINDOW_DAYS - 1L).atStartOfDay(), today.plusDays(1).atStartOfDay());
        int updated = 0;
        for (Integer productId : products) {
            int next = generatedStock(productId, sold.getOrDefault(productId, 0L));
            updated += jdbc.update("UPDATE products SET stock = ? WHERE id = ? AND (stock IS NULL OR stock <> ?)",
                    next, productId, next);
        }
        if (updated > 0 && productListCache != null) productListCache.evictAfterCommit();
        return updated;
    }

    static int generatedStock(int productId, long paidQuantity) {
        int openingStock = 1 + Math.floorMod(mixedHash("demo-stock:" + productId), 60);
        return (int) Math.max(1L, openingStock - Math.max(0L, paidQuantity));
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
                                int updatedOrders, int updatedStocks, boolean alreadyDistributed) {
    }
}
