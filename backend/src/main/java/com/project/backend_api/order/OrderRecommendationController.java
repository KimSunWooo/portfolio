package com.project.backend_api.order;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

@RestController
@RequestMapping("/api/admin/order-recommendations")
public class OrderRecommendationController {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final JdbcTemplate jdbc;

    public OrderRecommendationController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public RecommendationResponse recommendations(
            @RequestParam(defaultValue = "DEMO") String source,
            @RequestParam(defaultValue = "30") int lookbackDays,
            @RequestParam(defaultValue = "7") int leadDays,
            @RequestParam(defaultValue = "7") int safetyDays
    ) {
        if (!List.of("LIVE", "DEMO").contains(source) || lookbackDays < 7 || lookbackDays > 365
                || leadDays < 1 || leadDays > 90 || safetyDays < 0 || safetyDays > 90) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "조회 출처 또는 기간 범위를 확인해 주세요.");
        }
        LocalDate today = LocalDate.now(SEOUL);
        LocalDateTime from = today.minusDays(lookbackDays - 1L).atStartOfDay();
        LocalDateTime until = today.plusDays(1).atStartOfDay();
        List<ProductDemand> products = jdbc.query("""
                SELECT p.id, p.name, COALESCE(p.stock, 0) AS system_stock,
                       COALESCE(s.sold_qty, 0) AS sold_qty,
                       COALESCE(d.sold_qty, 0) AS seeded_sold_qty
                FROM products p
                LEFT JOIN (
                    SELECT l.product_id, SUM(l.quantity) AS sold_qty
                    FROM purchase_orders o
                    JOIN purchase_lines l ON l.order_key = o.order_key
                    WHERE o.record_source = ? AND o.purchased_at >= ? AND o.purchased_at < ?
                      AND l.line_status = 'PAID' AND l.product_id IS NOT NULL
                    GROUP BY l.product_id
                ) s ON s.product_id = p.id
                LEFT JOIN (
                    SELECT l.product_id, SUM(l.quantity) AS sold_qty
                    FROM purchase_orders o
                    JOIN purchase_lines l ON l.order_key = o.order_key
                    WHERE o.record_source = 'DEMO'
                      AND (o.seed_batch_id IS NOT NULL OR o.order_key LIKE 'demo-purchase-%')
                      AND o.purchased_at < ? AND l.line_status = 'PAID' AND l.product_id IS NOT NULL
                    GROUP BY l.product_id
                ) d ON d.product_id = p.id
                WHERE p.status = 'SALE'
                ORDER BY sold_qty DESC, p.id
                """, (rs, rowNum) -> {
            long sold = rs.getLong("sold_qty");
            int stock = rs.getInt("system_stock");
            long seedSold = rs.getLong("seeded_sold_qty");
            long scenarioStock = scenarioStock(source, stock, seedSold);
            return new ProductDemand(rs.getInt("id"), rs.getString("name"), stock, seedSold, scenarioStock, sold,
                    sold == 0 ? null : suggested(sold, lookbackDays, leadDays + safetyDays, scenarioStock, 0));
        }, source, from, until, until);
        return new RecommendationResponse(source, from.toString(), until.toString(), lookbackDays,
                leadDays, safetyDays, "DEMO의 시연 재고는 시스템 재고에서 재고 미차감 시드 판매량을 차감한 가상값입니다. 실제 재고가 아니며 실사 수량으로 확인하세요.", products);
    }

    public static long scenarioStock(String source, long systemStock, long seededSold) {
        return "DEMO".equals(source) ? Math.max(0, systemStock - seededSold) : systemStock;
    }

    public static long suggested(long sold, int lookbackDays, int coverageDays, long countedStock, long incomingStock) {
        long target = (sold * coverageDays + lookbackDays - 1) / lookbackDays;
        return Math.max(0, target - countedStock - incomingStock);
    }

    public record ProductDemand(int id, String name, int systemStock, long seededSoldQuantity, long scenarioStock, long soldQuantity, Long provisionalQuantity) {
    }

    public record RecommendationResponse(String source, String from, String until, int lookbackDays,
                                         int leadDays, int safetyDays, String note, List<ProductDemand> products) {
    }
}
