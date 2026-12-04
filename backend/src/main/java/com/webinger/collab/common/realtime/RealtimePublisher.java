package com.webinger.collab.common.realtime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Pushes to one user's STOMP topics (/user/queue/messages, /user/queue/notifications). Sent after the surrounding
 * transaction commits, so nobody is told about something that was then rolled back.
 */
@Component
public class RealtimePublisher {
    public static final String MESSAGES = "/queue/messages";
    public static final String NOTIFICATIONS = "/queue/notifications";
    private static final Logger log = LoggerFactory.getLogger(RealtimePublisher.class);

    private final SimpMessagingTemplate broker;

    public RealtimePublisher(SimpMessagingTemplate broker) {
        this.broker = broker;
    }

    public void toUser(String userPublicId, String queue, Object payload) {
        Runnable send = () -> {
            try {
                broker.convertAndSendToUser(userPublicId, queue, payload);
            } catch (RuntimeException e) {
                log.warn("Real-time push to {} failed: {}", userPublicId, e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }
}
