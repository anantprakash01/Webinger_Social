package com.webinger.collab.common.monitoring;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * The marketplace's own metrics, next to the automatic ones (HTTP, JVM, database pool). Published at
 * /actuator/prometheus with the prefix collab_; Grafana charts them and the alert rules in monitoring/ watch them.
 * Every name and tag value here is fixed and low in number: never put an id, email or amount in a tag.
 */
@Component
public class BusinessMetrics {
    private final MeterRegistry registry;
    private final Clock clock;
    private final AtomicLong outboxPending = new AtomicLong();
    private final AtomicLong reconciliationMismatches = new AtomicLong();
    private final Map<String, AtomicLong> jobLastRun = new ConcurrentHashMap<>();

    public BusinessMetrics(MeterRegistry registry, Clock clock) {
        this.registry = registry;
        this.clock = clock;
        Gauge.builder("collab.outbox.pending.emails", outboxPending, AtomicLong::get).description("Emails waiting to be sent").register(registry);
        Gauge.builder("collab.reconciliation.mismatches", reconciliationMismatches, AtomicLong::get)
                .description("Ledger reconciliation mismatches at the last check (should be 0)").register(registry);
    }

    /** An order event: CREATE, ACCEPT, DECLINE, EXPIRE, APPROVE, AUTO_APPROVE, DISPUTE, ADMIN_REFUND, … */
    public void orderEvent(String type) {
        Counter.builder("collab.order.events").description("Order state changes").tag("type", type).register(registry).increment();
    }

    /** Money returned to brands, in paise. */
    public void refunded(long cents) {
        if (cents > 0) Counter.builder("collab.refunds.paise").description("Money refunded to brands").register(registry).increment(cents);
    }

    /** A payment that could not be used: DECLINED (simulator), SIGNATURE (forged or broken proof), AMOUNT_MISMATCH. */
    public void paymentFailed(String reason) {
        Counter.builder("collab.payments.failed").description("Payments that failed or were refused").tag("reason", reason).register(registry).increment();
    }

    /** An email delivery outcome: sent, retry, failed, skipped, expired. */
    public void email(String outcome) {
        Counter.builder("collab.emails").description("Email delivery outcomes").tag("outcome", outcome).register(registry).increment();
    }

    public void setOutboxPending(long n) {
        outboxPending.set(n);
    }

    /** A request refused by the rate limiter: signin, user or anonymous. */
    public void rateLimited(String kind) {
        Counter.builder("collab.rate.limited").description("Requests refused with 429").tag("kind", kind).register(registry).increment();
    }

    /** A 500: an exception no handler expected (also sent to Sentry when it is configured). */
    public void unhandledError() {
        Counter.builder("collab.errors.unhandled").description("Unexpected server errors (500)").register(registry).increment();
    }

    public void setReconciliationMismatches(long n) {
        reconciliationMismatches.set(n);
    }

    /** A scheduled job finished a run; alerts fire when a job stops running. */
    public void jobRan(String job) {
        jobLastRun.computeIfAbsent(job, j -> {
            AtomicLong last = new AtomicLong();
            Gauge.builder("collab.job.last.success", last, AtomicLong::get).description("When the job last finished, in epoch seconds").tag("job", j)
                    .baseUnit("seconds").register(registry);
            return last;
        }).set(clock.instant().getEpochSecond());
    }
}
