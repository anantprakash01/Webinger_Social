package com.webinger.collab.finance.service;

import com.webinger.collab.common.monitoring.BusinessMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the 7 reconciliation checks every 5 minutes and publishes the mismatch count (collab_reconciliation_mismatches),
 * so an alert fires within minutes of the ledger and the payment, payout or invoice records disagreeing (CLAUDE.md:
 * "zero ledger mismatches" is the launch gate). The admin finance page shows the details.
 */
@Component
@ConditionalOnProperty(prefix = "app", name = "jobs-enabled", havingValue = "true", matchIfMissing = true)
public class FinanceJobs {
    private static final Logger log = LoggerFactory.getLogger(FinanceJobs.class);
    private final FinanceService finance;
    private final BusinessMetrics metrics;

    public FinanceJobs(FinanceService finance, BusinessMetrics metrics) {
        this.finance = finance;
        this.metrics = metrics;
    }

    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT1M")
    public void run() {
        var r = finance.reconcileNow();
        metrics.setReconciliationMismatches(r.mismatches().size());
        if (!r.ok()) {
            r.mismatches().forEach(m -> log.error("Reconciliation mismatch: check={} ref={} expected={} actual={} ({})", m.check(), m.ref(), m.expectedCents(),
                    m.actualCents(), m.note()));
        }
        metrics.jobRan("reconciliation");
    }
}
