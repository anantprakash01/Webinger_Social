package com.webinger.collab.messaging;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Sends queued emails every 10 seconds when app.mail.enabled=true (and scheduled jobs are on). */
@Component
@EnableScheduling
@ConditionalOnProperty(prefix = "app", name = "jobs-enabled", havingValue = "true", matchIfMissing = true)
public class EmailJobs {
    private final EmailDelivery delivery;

    private final com.webinger.collab.common.monitoring.BusinessMetrics metrics;

    public EmailJobs(EmailDelivery delivery, com.webinger.collab.common.monitoring.BusinessMetrics metrics) {
        this.metrics = metrics;
        this.delivery = delivery;
    }

    @Scheduled(fixedDelayString = "${app.mail.poll:PT10S}", initialDelayString = "PT15S")
    public void run() {
        delivery.deliverDue();
        metrics.jobRan("email-delivery");
    }
}
