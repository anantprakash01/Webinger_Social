package com.webinger.collab.order.service;

/**
 * Published after every order event (CREATE and each state-machine transition), so other modules can react
 * without the order module knowing them (CLAUDE.md §6): notifications today, more later.
 * `actorId` is null for the scheduled jobs. Amounts in paise.
 */
public record OrderChanged(String orderId, String type, Long actorId, String note, Long brandUserId, Long creatorUserId, String title, String brandName,
        String creatorName, long creatorPayoutCents, long totalCents, long refundedCents) {}
