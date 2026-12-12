package com.project.backend_api.ax;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

import static com.project.backend_api.ax.AxTypes.Kind;
import static com.project.backend_api.ax.AxTypes.MAX_WORKERS;

@Component
@EnableScheduling
@ConditionalOnExpression("${app.ax.enabled:false} && ${app.ax.worker-enabled:true}")
class AxWorker {
    private static final Logger log = LoggerFactory.getLogger(AxWorker.class);
    private final String workerId = AxStore.id();
    private final ExecutorService pool = Executors.newFixedThreadPool(MAX_WORKERS,
            Thread.ofPlatform().daemon().name("ax-sales-", 0).factory());
    private final Semaphore permits = new Semaphore(MAX_WORKERS);
    private final AxStore store;
    private final AxRuntime runtime;
    private final AxSalesWorkflow sales;

    AxWorker(AxStore store, AxRuntime runtime, AxSalesWorkflow sales) {
        this.store = store;
        this.runtime = runtime;
        this.sales = sales;
    }

    @Scheduled(fixedDelayString = "${app.ax.poll-delay-ms:250}")
    void poll() {
        if (permits.availablePermits() == 0) {
            return;
        }
        for (String goalId : store.candidates(8).stream().distinct().toList()) {
            if (!permits.tryAcquire()) {
                break;
            }
            boolean submitted = false;
            try {
                AxRuntime.Claim claim = runtime.claim(goalId, workerId);
                if (claim != null) {
                    pool.execute(() -> execute(claim));
                    submitted = true;
                }
            } finally {
                if (!submitted) {
                    permits.release();
                }
            }
        }
    }

    private void execute(AxRuntime.Claim claim) {
        try {
            // At most one snapshot and one report stage are dispatched within a claim.
            for (int stage = 0; stage < 2; stage++) {
                AxRuntime.Operation op = runtime.begin(claim);
                if (op == null) {
                    return;
                }
                Object payload = op.kind() == Kind.SALES_SUMMARY
                        ? sales.capture(op.goal(), op.timeoutSeconds())
                        : sales.render(op.goal(), op.snapshot());
                if (!runtime.complete(op, payload) || op.kind() == Kind.REPORT_RENDER) {
                    return;
                }
            }
        } catch (RuntimeException failure) {
            try {
                runtime.failed(claim, failure);
            } catch (RuntimeException stateUnavailable) {
                log.warn("AX claim {} could not record failure; lease recovery will retry ({})",
                        claim.taskId(), stateUnavailable.getClass().getSimpleName());
            }
        } finally {
            permits.release();
        }
    }

    @PreDestroy
    void shutdown() {
        pool.shutdownNow();
    }
}
