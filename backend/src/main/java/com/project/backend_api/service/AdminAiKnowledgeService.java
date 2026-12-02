package com.project.backend_api.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.project.backend_api.purchase.PurchaseAnalyticsService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Read-only, bounded facts for admin questions. The model never receives a SQL or URL execution tool. */
@Service
public class AdminAiKnowledgeService {
    private static final Pattern SECRET_CODE_LINE = Pattern.compile(
            "(?i)password|passwd|secret|private.key|api.key|payment.key|authorization|bearer|주민등록|비밀번호");
    private static final String DEMO_ORDER_SERVICE = "backend/src/main/java/com/project/backend_api/order/DemoOrderService.java";
    private static final List<String> DEMO_CANCEL_TERMS = List.of(
            "where id = ? and line_status = 'paid' and stock_restored = 0", "restorestock", "cancelintransaction");
    private static final DateTimeFormatter SQL_DAY_START = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss");
    private static final String REPO = "KimSunWooo/portfolio";
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}_./-]{2,}");
    private static final Pattern PRODUCT_ID = Pattern.compile("(?:상품|제품|product)\\s*#?(\\d{1,9})", Pattern.CASE_INSENSITIVE);
    private static final Pattern MEMBER_ID = Pattern.compile("(?:회원|사용자|고객|user)\\s*#?(\\d{1,15})", Pattern.CASE_INSENSITIVE);
    private static final Pattern ORDER_KEY = Pattern.compile("(?:주문번호|order.key|order id)\\s*[:#]?\\s*([a-zA-Z0-9_-]{6,64})", Pattern.CASE_INSENSITIVE);
    private final JdbcTemplate jdbc;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final String codeRef;
    private volatile List<String> codePaths = List.of();
    private volatile long pathsFetchedAt;

    public AdminAiKnowledgeService(JdbcTemplate jdbc, @Value("${AI_CODE_GITHUB_REF:main}") String codeRef) {
        this.jdbc = jdbc;
        this.codeRef = codeRef.matches("[A-Za-z0-9._/-]{1,80}") ? codeRef : "main";
    }

    public Knowledge search(String question) {
        return search(question, Clock.system(PurchaseAnalyticsService.SEOUL));
    }

    Knowledge search(String question, Clock clock) {
        String q = question.toLowerCase(Locale.ROOT);
        LocalDate today = LocalDate.now(clock.withZone(PurchaseAnalyticsService.SEOUL));
        StringBuilder facts = new StringBuilder();
        List<CodeSource> sources = new ArrayList<>();
        PurchaseSummary purchases = null;
        if (contains(q, "구매", "판매", "주문", "매출", "purchase", "sales", "order", "운영", "현황")) {
            purchases = appendPurchases(facts, today);
            appendOrderLookup(question, facts);
        }
        if (contains(q, "결제", "취소", "환불", "payment", "refund")) {
            appendPayments(facts, today);
        }
        if (contains(q, "재고", "상품", "발주", "stock", "product", "inventory", "운영", "현황")) {
            appendStock(facts);
            appendProductLookup(question, facts);
        }
        if (contains(q, "회원", "사용자", "고객", "가입", "user", "member", "customer", "운영", "현황")) {
            appendMembers(facts);
            appendMemberLookup(question, facts);
        }
        if (contains(q, "게시판", "게시글", "공지", "커뮤니티", "community", "notice", "faq", "운영", "현황")) {
            appendCommunity(facts);
        }
        if (contains(q, "포트폴리오", "프로젝트", "이력", "기술스택", "portfolio", "project", "resume")) {
            appendPortfolio(facts);
        }
        if (contains(q, "프로젝트", "코드", "구현", "깃허브", "github", "repository", "readme", "spring", "next", "docker", "kafka", "redis", "java", "react", "frontend", "backend", "구조", "배포", "장바구니", "로그인", "인증")) {
            appendCode(question, facts, sources);
        }
        return new Knowledge(facts.toString(), List.copyOf(sources), purchases);
    }

    private PurchaseSummary appendPurchases(StringBuilder facts, LocalDate today) {
        LocalDate from = today.minusDays(29);
        LocalDate monthlyFrom = today.minusDays(364);
        String start = atStartOfDay(from);
        String end = atStartOfDay(today.plusDays(1));
        List<PurchaseTotals> bySource = jdbc.query("""
                SELECT o.record_source, COUNT(DISTINCT o.order_key) AS orders,
                       COALESCE(SUM(l.quantity),0) AS quantity, COALESCE(SUM(l.line_amount),0) AS sales
                FROM purchase_orders o JOIN purchase_lines l ON l.order_key=o.order_key
                WHERE l.line_status='PAID' AND o.purchased_at >= ? AND o.purchased_at < ?
                GROUP BY o.record_source
                ORDER BY o.record_source
                """, (rs, row) -> new PurchaseTotals(rs.getString("record_source"), rs.getLong("orders"),
                rs.getLong("quantity"), rs.getBigDecimal("sales")), start, end);
        var purchases = new PurchaseSummary(from, today, bySource);
        facts.append("\n<paid_purchases period='last_30_days' date_basis='Asia/Seoul' from_inclusive='")
                .append(from).append("' to_inclusive='").append(today).append("'>\n")
                .append(purchases.totals()).append('\n');
        jdbc.query("""
                SELECT o.order_key, o.purchased_at, o.record_source, SUM(l.quantity) qty, SUM(l.line_amount) amount
                FROM purchase_orders o JOIN purchase_lines l ON l.order_key=o.order_key
                WHERE l.line_status='PAID' AND o.purchased_at >= ? AND o.purchased_at < ?
                GROUP BY o.order_key, o.purchased_at, o.record_source
                ORDER BY o.purchased_at DESC LIMIT 8
                """, (RowCallbackHandler) rs -> facts.append("주문 ").append(safe(rs.getString("order_key"), 64)).append(" / ")
                .append(rs.getString("purchased_at")).append(" / ").append(rs.getString("record_source"))
                .append(" / ").append(rs.getLong("qty")).append("개 / ").append(rs.getLong("amount")).append("원\n"),
                start, end);
        facts.append("</paid_purchases>\n");
        facts.append("<monthly_paid_sales period='last_365_days' date_basis='Asia/Seoul' from_inclusive='")
                .append(monthlyFrom).append("' to_inclusive='").append(today).append("'>\n");
        jdbc.query("""
                SELECT DATE_FORMAT(o.purchased_at,'%Y-%m') month, o.record_source source,
                       COUNT(DISTINCT o.order_key) orders, SUM(l.quantity) qty, SUM(l.line_amount) amount
                FROM purchase_orders o JOIN purchase_lines l ON l.order_key=o.order_key
                WHERE l.line_status='PAID' AND o.purchased_at >= ? AND o.purchased_at < ?
                GROUP BY month, o.record_source ORDER BY month DESC, o.record_source
                """, (RowCallbackHandler) rs -> facts.append(rs.getString("month")).append(' ').append(rs.getString("source"))
                .append(" / ").append(rs.getLong("orders")).append("건 / ").append(rs.getLong("qty"))
                .append("개 / ").append(rs.getLong("amount")).append("원\n"),
                atStartOfDay(monthlyFrom), end);
        facts.append("</monthly_paid_sales>\n");
        return purchases;
    }

    private static String atStartOfDay(LocalDate day) {
        return day.atStartOfDay().format(SQL_DAY_START);
    }

    private void appendStock(StringBuilder facts) {
        facts.append("\n<catalog_stock>\n");
        var summary = jdbc.queryForMap("""
                SELECT COUNT(*) products, COALESCE(SUM(COALESCE(stock,0)),0) units,
                       SUM(CASE WHEN COALESCE(stock,0) <= 5 THEN 1 ELSE 0 END) low_stock
                FROM products WHERE status='SALE'
                """);
        facts.append("판매 중 상품 ").append(summary.get("products")).append("종 / DB 재고 총 ")
                .append(summary.get("units")).append("개 / 재고 5개 이하 ")
                .append(summary.get("low_stock")).append("종\n");
        jdbc.query("""
                SELECT id, name, COALESCE(stock,0) stock, price FROM products WHERE status='SALE'
                ORDER BY stock ASC, id ASC LIMIT 12
                """, (RowCallbackHandler) rs -> facts.append("#").append(rs.getInt("id")).append(' ')
                .append(safe(rs.getString("name"), 80)).append(" / DB 재고 ").append(rs.getInt("stock"))
                .append("개 / 판매가 ").append(rs.getLong("price")).append("원\n"));
        facts.append("판매 중 상품 중 재고가 낮은 순서의 일부입니다. 실사 재고나 입고 일정은 확인되지 않았습니다.\n</catalog_stock>\n");
    }

    private void appendPayments(StringBuilder facts, LocalDate today) {
        facts.append("\n<payment_receipts period='last_30_days'>\n");
        jdbc.query("""
                SELECT status, COUNT(*) count, COALESCE(SUM(amount),0) amount
                FROM payment_histories WHERE created_at >= ? AND created_at < ?
                GROUP BY status ORDER BY count DESC LIMIT 12
                """, (RowCallbackHandler) rs -> facts.append(safe(rs.getString("status"), 40))
                .append(" / ").append(rs.getLong("count")).append("건 / 영수증 금액 합계 ")
                .append(rs.getLong("amount")).append("원\n"),
                today.minusDays(29).atStartOfDay(), today.plusDays(1).atStartOfDay());
        facts.append("결제 영수증 집계입니다. 상품별 구매·판매 실적은 purchase_orders/lines와 구분합니다. 결제 키·이메일은 조회하지 않습니다.\n</payment_receipts>\n");
    }

    private void appendOrderLookup(String question, StringBuilder facts) {
        Matcher key = ORDER_KEY.matcher(question);
        if (!key.find()) return;
        facts.append("\n<requested_order>\n");
        jdbc.query("""
                SELECT o.order_key, o.purchased_at, o.record_source, l.product_name, l.quantity,
                       l.line_amount, l.line_status FROM purchase_orders o
                JOIN purchase_lines l ON l.order_key=o.order_key WHERE o.order_key=? ORDER BY l.id LIMIT 20
                """, (RowCallbackHandler) rs -> facts.append(safe(rs.getString("order_key"), 64)).append(" / ")
                .append(rs.getString("purchased_at")).append(" / ").append(rs.getString("record_source"))
                .append(" / ").append(safe(rs.getString("product_name"), 100))
                .append(" / ").append(rs.getInt("quantity")).append("개 / ")
                .append(rs.getLong("line_amount")).append("원 / ").append(rs.getString("line_status")).append('\n'), key.group(1));
        facts.append("</requested_order>\n");
    }

    private void appendProductLookup(String question, StringBuilder facts) {
        Matcher id = PRODUCT_ID.matcher(question);
        if (!id.find()) return;
        facts.append("\n<requested_product>\n");
        jdbc.query("SELECT id, name, category, status, stock, price FROM products WHERE id=? LIMIT 1",
                (RowCallbackHandler) rs -> facts.append('#').append(rs.getInt("id")).append(' ')
                        .append(safe(rs.getString("name"), 100)).append(" / ")
                        .append(safe(rs.getString("category"), 50)).append(" / ")
                        .append(rs.getString("status")).append(" / DB 재고 ")
                        .append(rs.getInt("stock")).append("개 / 판매가 ").append(rs.getLong("price")).append("원\n"),
                Long.parseLong(id.group(1)));
        facts.append("</requested_product>\n");
    }

    private void appendMemberLookup(String question, StringBuilder facts) {
        Matcher id = MEMBER_ID.matcher(question);
        if (!id.find()) return;
        facts.append("\n<requested_member>\n");
        jdbc.query("""
                SELECT id, name, role, order_count, total_spent, created_at
                FROM users WHERE id=? LIMIT 1
                """, (RowCallbackHandler) rs -> facts.append("#").append(rs.getLong("id"))
                .append(" / 이름 ").append(safe(rs.getString("name"), 50))
                .append(" / 역할 ").append(rs.getString("role"))
                .append(" / 주문 ").append(rs.getInt("order_count"))
                .append(" / 누적금액 ").append(rs.getLong("total_spent"))
                .append(" / 가입 ").append(rs.getString("created_at")).append('\n'), Long.parseLong(id.group(1)));
        facts.append("</requested_member>\n");
    }

    private void appendCommunity(StringBuilder facts) {
        facts.append("\n<community>\n");
        jdbc.query("SELECT category, COUNT(*) count FROM community_posts GROUP BY category",
                (RowCallbackHandler) rs -> facts.append(rs.getString("category")).append(" 게시글 ").append(rs.getLong("count")).append("건\n"));
        jdbc.query("SELECT id, category, title, created_at FROM community_posts ORDER BY created_at DESC LIMIT 8",
                (RowCallbackHandler) rs -> facts.append('#').append(rs.getInt("id")).append(" / ").append(rs.getString("category"))
                        .append(" / ").append(safe(rs.getString("title"), 120))
                        .append(" / ").append(rs.getString("created_at")).append('\n'));
        facts.append("최근 게시글 일부입니다.\n</community>\n");
    }

    private void appendPortfolio(StringBuilder facts) {
        facts.append("\n<portfolio_projects>\n");
        jdbc.query("""
                SELECT id, title, tech_stack, status, github_url, project_url, description
                FROM projects ORDER BY is_featured DESC, sort_order ASC, id DESC LIMIT 8
                """, (RowCallbackHandler) rs -> facts.append('#').append(rs.getInt("id"))
                .append(" / ").append(safe(rs.getString("title"), 150))
                .append(" / ").append(safe(rs.getString("tech_stack"), 250))
                .append(" / ").append(rs.getString("status"))
                .append(" / GitHub ").append(safe(rs.getString("github_url"), 250))
                .append(" / URL ").append(safe(rs.getString("project_url"), 250))
                .append(" / ").append(safe(rs.getString("description"), 500)).append('\n'));
        facts.append("프로젝트 목록은 정렬된 일부입니다.\n</portfolio_projects>\n");
    }

    private void appendMembers(StringBuilder facts) {
        var summary = jdbc.queryForMap("""
                SELECT COUNT(*) members, COALESCE(SUM(order_count),0) orders,
                       COALESCE(SUM(total_spent),0) total_spent FROM users WHERE role='ROLE_USER'
                """);
        facts.append("\n<members>\n회원 ").append(summary.get("members"))
                .append("명 / 누적 주문 수 ").append(summary.get("orders"))
                .append(" / 누적 구매금액(원) ").append(summary.get("total_spent")).append('\n');
        jdbc.query("""
                SELECT id, name, order_count, total_spent, created_at FROM users
                WHERE role='ROLE_USER' ORDER BY created_at DESC, id DESC LIMIT 8
                """, (RowCallbackHandler) rs -> facts.append("회원 #").append(rs.getLong("id"))
                .append(" / 이름 ").append(safe(rs.getString("name"), 50))
                .append(" / 주문 ").append(rs.getInt("order_count"))
                .append(" / 누적금액 ").append(rs.getLong("total_spent"))
                .append(" / 가입 ").append(rs.getString("created_at")).append('\n'));
        facts.append("비밀번호·주민등록번호·전화번호·이메일은 조회하지 않습니다. 목록은 최근 가입 일부입니다.\n</members>\n");
    }

    private void appendCode(String question, StringBuilder facts, List<CodeSource> sources) {
        boolean demoCancel = isDemoOrderCancellation(question);
        List<String> terms = words(question);
        List<String> selected = demoCancel ? List.of(DEMO_ORDER_SERVICE) : rankedPaths(paths(), terms, question);
        if (selected.isEmpty() && question.toLowerCase(Locale.ROOT).contains("readme")) selected = List.of("README.md");
        for (String path : selected) {
            try {
                String url = "https://raw.githubusercontent.com/" + REPO + "/" + codeRef + "/" + path;
                HttpResponse<String> response = get(url);
                if (response.statusCode() != 200 || response.body().length() > 300_000) continue;
                CodeExcerpt excerpt = demoCancel ? demoCancelExcerpt(response.body()) : codeExcerpt(response.body(), terms);
                if (excerpt.text().isBlank() || (demoCancel && !hasDemoCancelAnchor(excerpt))) continue;
                String link = "https://github.com/" + REPO + "/blob/" + codeRef + "/" + path
                        + "#L" + excerpt.firstLine();
                facts.append("\n<repository_file path='").append(path).append("' url='").append(link).append("'>\n")
                        .append(excerpt.text()).append("\n</repository_file>\n");
                sources.add(new CodeSource(path, link));
            } catch (IOException | InterruptedException failure) {
                if (failure instanceof InterruptedException) { Thread.currentThread().interrupt(); break; }
            }
        }
        if (sources.isEmpty()) facts.append("\n관련 GitHub 코드 발췌를 확인하지 못했습니다. 확인 범위를 밝혀 주세요.\n");
    }

    private List<String> paths() {
        if (!codePaths.isEmpty() && System.currentTimeMillis() - pathsFetchedAt < 30 * 60_000L) return codePaths;
        synchronized (this) {
            if (!codePaths.isEmpty() && System.currentTimeMillis() - pathsFetchedAt < 30 * 60_000L) return codePaths;
            try {
                HttpResponse<String> response = get("https://api.github.com/repos/" + REPO + "/git/trees/"
                        + URLEncoder.encode(codeRef, StandardCharsets.UTF_8) + "?recursive=1");
                if (response.statusCode() == 200) {
                    List<String> found = new ArrayList<>();
                    JsonNode tree = json.readTree(response.body()).path("tree");
                    for (JsonNode item : tree) {
                        String path = item.path("path").asText();
                        if ("blob".equals(item.path("type").asText()) && allowed(path)) found.add(path);
                    }
                    if (!found.isEmpty()) { codePaths = List.copyOf(found); pathsFetchedAt = System.currentTimeMillis(); }
                }
            } catch (IOException | InterruptedException ignored) {
                if (ignored instanceof InterruptedException) Thread.currentThread().interrupt();
            }
            return codePaths.isEmpty() ? List.of("README.md") : codePaths;
        }
    }

    static boolean allowed(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (!path.matches("[A-Za-z0-9_./-]{1,250}") || lower.contains("..")
                || lower.contains("secret") || lower.contains("credential") || lower.contains("password")
                || lower.contains(".env") || lower.contains("/test/") || lower.contains("/node_modules/")) return false;
        return path.equals("README.md") || (path.startsWith("docs/") && lower.endsWith(".md"))
                || (path.startsWith("backend/src/main/java/") && lower.endsWith(".java"))
                || (path.startsWith("frontend/src/") && (lower.endsWith(".tsx") || lower.endsWith(".ts")));
    }

    static CodeExcerpt demoCancelExcerpt(String source) {
        return codeExcerpt(source, DEMO_CANCEL_TERMS);
    }

    private static boolean hasDemoCancelAnchor(CodeExcerpt excerpt) {
        return excerpt.text().toLowerCase(Locale.ROOT).contains(DEMO_CANCEL_TERMS.getFirst());
    }

    static boolean isDemoOrderCancellation(String question) {
        String q = question.toLowerCase(Locale.ROOT);
        return (contains(q, "데모 주문", "demo order", "demoorder") && contains(q, "취소", "cancel"))
                || (contains(q, "주문 취소", "order cancellation") && contains(q, "중복 복구", "재고 복구", "stock_restored"));
    }

    private static List<String> rankedPaths(List<String> paths, List<String> terms, String question) {
        return paths.stream()
                .map(path -> Map.entry(path, score(path, terms, question)))
                .filter(entry -> entry.getValue() > 0)
                .sorted(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue).reversed())
                .limit(3).map(Map.Entry::getKey).toList();
    }

    private static int score(String path, List<String> terms, String question) {
        String name = path.toLowerCase(Locale.ROOT);
        int score = 0;
        for (String term : terms) if (term.length() >= 3 && name.contains(term)) score += term.length() > 3 ? 5 : 2;
        if (contains(question.toLowerCase(Locale.ROOT), "구매", "판매", "발주") && name.contains("purchase")) score += 8;
        if (contains(question.toLowerCase(Locale.ROOT), "재고", "상품") && name.contains("product")) score += 8;
        if (contains(question.toLowerCase(Locale.ROOT), "회원", "사용자") && name.contains("user")) score += 8;
        if ((question.contains("채팅") || terms.contains("ai") || terms.contains("llm")) && name.contains("aichat")) score += 8;
        if (question.contains("장바구니") && name.contains("cart")) score += 8;
        if (contains(question.toLowerCase(Locale.ROOT), "로그인", "인증") && (name.contains("auth") || name.contains("login") || name.contains("jwt"))) score += 8;
        if (question.contains("배포") && (name.contains("deploy") || name.contains("compose"))) score += 8;
        if (question.contains("카프카") && name.contains("kafka")) score += 8;
        if (question.contains("레디스") && name.contains("redis")) score += 8;
        return score;
    }

    private HttpResponse<String> get(String url) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(6))
                .header("Accept", "application/vnd.github+json").GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static List<String> words(String value) {
        List<String> result = new ArrayList<>();
        Matcher matcher = WORD.matcher(value.toLowerCase(Locale.ROOT));
        while (matcher.find() && result.size() < 15) result.add(matcher.group());
        return result;
    }

    private static boolean contains(String question, String... words) {
        for (String word : words) if (question.contains(word)) return true;
        return false;
    }

    private static String safe(String value, int max) {
        String redacted = AiInputRedactor.redact(value == null ? "" : value).replace("<", "&lt;").replace(">", "&gt;");
        return redacted.length() <= max ? redacted : redacted.substring(0, max) + "…";
    }

    static CodeExcerpt codeExcerpt(String value, List<String> terms) {
        List<String> lines = value.lines().toList();
        int bestLine = 0;
        int bestScore = 0;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (SECRET_CODE_LINE.matcher(line).find() || !line.equals(AiInputRedactor.redact(line))) continue;
            String lower = line.toLowerCase(Locale.ROOT);
            int score = 0;
            for (String term : terms) {
                if (term.length() >= 3 && lower.contains(term)) score += term.length();
            }
            if (score > bestScore) {
                bestLine = i;
                bestScore = score;
            }
        }
        int start = Math.max(0, bestLine - 5);
        StringBuilder excerpt = new StringBuilder();
        for (int i = start; i < Math.min(lines.size(), bestLine + 30); i++) {
            String line = lines.get(i);
            if (!SECRET_CODE_LINE.matcher(line).find()) {
                String redacted = AiInputRedactor.redact(line);
                String clipped = redacted.length() <= 250 ? redacted : redacted.substring(0, 250) + "…";
                excerpt.append(i + 1).append(": ").append(clipped).append('\n');
            }
        }
        return new CodeExcerpt(safe(excerpt.toString(), 3000), bestLine + 1);
    }

    record CodeExcerpt(String text, int firstLine) { }

    public record CodeSource(String path, String url) { }
    record PurchaseTotals(String source, long orders, long quantity, BigDecimal sales) {
        String describe() {
            return "주문 수: " + orders + ", 판매 수량: " + quantity + ", 판매금액(원): " + sales;
        }
    }

    record PurchaseSummary(LocalDate from, LocalDate to, List<PurchaseTotals> bySource) {
        String period() {
            return from + " ~ " + to + " (Asia/Seoul)";
        }

        String totals() {
            var total = new PurchaseTotals("ALL", bySource.stream().mapToLong(PurchaseTotals::orders).sum(),
                    bySource.stream().mapToLong(PurchaseTotals::quantity).sum(),
                    bySource.stream().map(PurchaseTotals::sales).reduce(BigDecimal.ZERO, BigDecimal::add));
            StringBuilder summary = new StringBuilder(total.describe());
            for (PurchaseTotals source : bySource) {
                summary.append("\n- ").append(source.source()).append(" / ").append(source.describe());
            }
            return summary.toString();
        }
    }

    public record Knowledge(String context, List<CodeSource> sources, PurchaseSummary purchases) { }
}
