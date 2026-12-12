package com.project.backend_api.ax;

import com.project.backend_api.purchase.PurchaseAnalyticsService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.json.JsonMapper;

import java.util.concurrent.CountDownLatch;

import static com.project.backend_api.ax.AxTypes.Kind;

// Runs a real worker step in a separate JVM against the parent test's isolated database.
public final class AxWorkerProcessFixture {
    public static void main(String[] args) throws Exception {
        var source = new DriverManagerDataSource(System.getenv("AX_TEST_JDBC"), System.getenv("AX_TEST_DB_USER"),
                System.getenv("AX_TEST_DB_CREDENTIAL"));
        var jdbc = new JdbcTemplate(source);
        var tx = new DataSourceTransactionManager(source);
        var json = new AxJson(JsonMapper.builder().findAndAddModules().build());
        var store = new AxStore(jdbc, tx);
        var purchase = new PurchaseAnalyticsService(jdbc, PurchaseAnalyticsService.snapshotOperations(tx));
        var sale = new AxSalesWorkflow(purchase, tx, store, json);
        var runtime = new AxRuntime(store, new AxAccess(jdbc), sale, json);
        var claim = runtime.claim(args[0], AxStore.id());
        var op = runtime.begin(claim);
        if ("read".equals(args[1])) {
            if (op.kind() != Kind.SALES_SUMMARY || !runtime.complete(op, sale.capture(op, runtime))) {
                throw new IllegalStateException("Snapshot was not committed");
            }
            new CountDownLatch(1).await();
            return;
        }
        if (op.kind() != Kind.REPORT_RENDER || !runtime.complete(op, sale.render(op.goal(), op.snapshot()))) {
            throw new IllegalStateException("The saved snapshot was not reused");
        }
    }
}
