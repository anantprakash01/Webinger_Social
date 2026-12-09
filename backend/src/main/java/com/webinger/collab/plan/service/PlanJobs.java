package com.webinger.collab.plan.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Renews plans or ends cancelled ones at the end of their period (FR-66). Simulate time runs it too. */
@Component
@ConditionalOnProperty(prefix = "app", name = "jobs-enabled", havingValue = "true", matchIfMissing = true)
public class PlanJobs {
    private static final Logger log = LoggerFactory.getLogger(PlanJobs.class);
    private final PlanService plans;

    private final com.webinger.collab.common.monitoring.BusinessMetrics metrics;

    public PlanJobs(PlanService plans, com.webinger.collab.common.monitoring.BusinessMetrics metrics) {
        this.metrics = metrics;
        this.plans = plans;
    }

    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT50S")
    public void run() {
        int changed = plans.runRenewals();
        if (changed > 0) log.info("Plan periods renewed or ended: {}", changed);
        metrics.jobRan("plan-renewals");
    }
}
