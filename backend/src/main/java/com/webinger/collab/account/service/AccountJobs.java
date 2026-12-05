package com.webinger.collab.account.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Erases accounts whose 30-day deletion grace period has passed (FR-06). Simulate time runs it too. */
@Component
@ConditionalOnProperty(prefix = "app", name = "jobs-enabled", havingValue = "true", matchIfMissing = true)
public class AccountJobs {
    private static final Logger log = LoggerFactory.getLogger(AccountJobs.class);
    private final AccountService accounts;

    private final com.webinger.collab.common.monitoring.BusinessMetrics metrics;

    public AccountJobs(AccountService accounts, com.webinger.collab.common.monitoring.BusinessMetrics metrics) {
        this.metrics = metrics;
        this.accounts = accounts;
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1M")
    public void run() {
        int n = accounts.runDeletions();
        if (n > 0) log.info("Accounts erased after their grace period: {}", n);
        metrics.jobRan("account-deletions");
    }
}
