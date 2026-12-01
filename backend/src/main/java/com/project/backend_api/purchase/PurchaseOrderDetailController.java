package com.project.backend_api.purchase;

import com.project.backend_api.security.SecurityRoles;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/api/admin/purchase-analytics/orders")
public class PurchaseOrderDetailController {
    private final JdbcTemplate jdbc;

    public PurchaseOrderDetailController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OrderPage orders(@RequestParam LocalDate from, @RequestParam LocalDate to,
                            @RequestParam(defaultValue = "ALL") String recordSource,
                            @RequestParam(required = false) List<String> product,
                            @RequestParam(required = false) List<String> category,
                            @RequestParam(required = false) List<String> ageBand,
                            @RequestParam(defaultValue = "0") int page,
                            @RequestParam(defaultValue = "10") int size) {
        if (page < 0 || size < 1 || size > 50
                || tooMany(product) || tooMany(category) || tooMany(ageBand)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "필터 또는 페이지 범위를 확인해 주세요.");
        }
        String source = SecurityRoles.isDemo() ? "DEMO" : recordSource;
        var query = new PurchaseAnalyticsQuery(from, to, "DAY", "SALES_AMOUNT", 5, product, category, ageBand, source);
        try {
            PurchaseAnalyticsService.validate(query);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage());
        }
        var filter = PurchaseAnalyticsService.Filter.of(query);
        String filters = " FROM purchase_orders o JOIN purchase_lines l ON l.order_key = o.order_key"
                + " WHERE " + filter.where() + " AND " + PurchaseAnalyticsService.PAID + "\n";
        List<Object> args = new ArrayList<>(Arrays.asList(filter.args()));
        Long total = jdbc.queryForObject("SELECT COUNT(DISTINCT o.order_key) " + filters,
                Long.class, args.toArray());
        String sql = """
                SELECT o.order_key, o.purchased_at, o.record_source,
                       COUNT(l.id) AS line_count, SUM(l.quantity) AS quantity,
                       SUM(l.line_amount) AS sales_amount,
                       GROUP_CONCAT(DISTINCT l.product_name ORDER BY l.product_name SEPARATOR ', ') AS products
                """ + filters + """
                GROUP BY o.order_key, o.purchased_at, o.record_source
                ORDER BY o.purchased_at DESC, o.order_key DESC
                LIMIT ? OFFSET ?
                """;
        args.add(size);
        args.add((long) page * size);
        List<OrderRow> rows = jdbc.query(sql, (rs, rowNum) -> new OrderRow(
                rs.getString("order_key"), rs.getTimestamp("purchased_at").toLocalDateTime().toString(),
                rs.getString("record_source"), rs.getInt("line_count"),
                rs.getLong("quantity"), rs.getLong("sales_amount"), rs.getString("products")),
                args.toArray());
        return new OrderPage(from.toString(), to.toString(), source, total == null ? 0 : total, page, size, rows);
    }

    private static boolean tooMany(List<String> values) {
        return values != null && values.size() > 30;
    }

    public record OrderRow(String orderKey, String purchasedAt, String recordSource,
                           int lineCount, long quantity, long salesAmount, String products) { }

    public record OrderPage(String from, String to, String recordSource, long total,
                            int page, int size, List<OrderRow> rows) { }
}
