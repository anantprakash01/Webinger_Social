package com.webinger.collab.order.service;

import com.webinger.collab.order.domain.Order;
import com.webinger.collab.order.repository.OrderRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only facts about orders for other modules (chat today): who takes part, the title and the status.
 * Depends on order data only, so modules the order service itself uses can call it without a cycle.
 */
@Service
public class OrderLookup {
    private final OrderRepository orders;
    private final com.webinger.collab.order.repository.BrandReviewRepository brandReviews;
    private final com.webinger.collab.order.repository.DisputeRepository disputes;
    private final com.webinger.collab.order.repository.ReviewRepository reviews;

    public OrderLookup(OrderRepository orders, com.webinger.collab.order.repository.BrandReviewRepository brandReviews,
            com.webinger.collab.order.repository.DisputeRepository disputes, com.webinger.collab.order.repository.ReviewRepository reviews) {
        this.orders = orders;
        this.brandReviews = brandReviews;
        this.disputes = disputes;
        this.reviews = reviews;
    }

    /** Creators' ratings of a brand (v2.5): average to one decimal (null without reviews) and the count. */
    public record BrandRating(Double ratingAvg, int ratingCount) {
        public static final BrandRating NONE = new BrandRating(null, 0);
    }

    @Transactional(readOnly = true)
    public Map<Long, BrandRating> brandRatings(Collection<Long> brandUserIds) {
        if (brandUserIds.isEmpty()) return Map.of();
        Map<Long, BrandRating> out = new java.util.HashMap<>();
        brandReviews.findByBrandUserIdIn(brandUserIds).stream().collect(Collectors.groupingBy(com.webinger.collab.order.domain.BrandReview::getBrandUserId))
                .forEach((id, list) -> out.put(id, new BrandRating(Math.round(list.stream().mapToInt(r -> r.getRating()).average().orElse(0) * 10) / 10.0, list.size())));
        return out;
    }

    public record OrderFacts(Long id, String publicId, Long brandUserId, Long creatorUserId, String title, String status) {
        public boolean completed() {
            return "COMPLETED".equals(status);
        }
    }

    private static OrderFacts facts(Order o) {
        return new OrderFacts(o.getId(), o.getPublicId(), o.getBrandUserId(), o.getCreatorUserId(), o.getTitle(), o.getStatus().name());
    }

    @Transactional(readOnly = true)
    public Optional<OrderFacts> byPublicId(String publicId) {
        return orders.findByPublicId(publicId).map(OrderLookup::facts);
    }

    @Transactional(readOnly = true)
    public Map<Long, OrderFacts> byIds(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return orders.findAllById(ids).stream().map(OrderLookup::facts).collect(Collectors.toMap(OrderFacts::id, f -> f));
    }

    /** Open disputes (admin summary). */
    @Transactional(readOnly = true)
    /** What the promos module needs after a transition: the status and what the brand paid and got back. */
    public record Settlement(Long id, String publicId, String status, long paidCents, long refundedCents, Long brandUserId, Long creatorUserId) {
        /** Closed unaccepted, or refunded in full: the brand ended up paying nothing. */
        public boolean brandPaidNothing() {
            return "CLOSED".equals(status) || ("REFUNDED".equals(status) && refundedCents >= paidCents);
        }
    }

    @Transactional(readOnly = true)
    public Optional<Settlement> settlement(String publicId) {
        return orders.findByPublicId(publicId).map(o -> new Settlement(o.getId(), o.getPublicId(), o.getStatus().name(), o.getPaymentAmountCents(),
                o.getPaymentRefundedCents(), o.getBrandUserId(), o.getCreatorUserId()));
    }

    /** A brand has had its first order once any order of theirs was not closed unaccepted (first-order-only codes). */
    @Transactional(readOnly = true)
    public boolean hadOrder(Long brandUserId) {
        return orders.existsByBrandUserIdAndStatusNot(brandUserId, OrderStateMachine.Status.CLOSED);
    }

    /** What the finance reconciliation needs about an order (v3.4). `totalCents` is what escrow holds while it is open. */
    public record PaymentFacts(String publicId, String status, String paymentStatus, long paymentAmountCents, long refundedCents, long totalCents, Instant createdAt) {}

    @Transactional(readOnly = true)
    public List<PaymentFacts> paymentFacts() {
        return orders.findAll().stream().map(o -> new PaymentFacts(o.getPublicId(), o.getStatus().name(), o.getPaymentStatus().name(), o.getPaymentAmountCents(),
                o.getPaymentRefundedCents(), o.amounts().totalCents(), o.getCreatedAt())).toList();
    }

    private static final java.util.Set<String> OPEN = java.util.Set.of("PENDING_ACCEPTANCE", "IN_PROGRESS", "DELIVERED", "DISPUTED");

    /** Orders still running for this brand or creator (account deletion waits for them). */
    @Transactional(readOnly = true)
    public long openOrdersOf(Long userId) {
        return java.util.stream.Stream.concat(orders.findByBrandUserId(userId).stream(), orders.findByCreatorUserId(userId).stream())
                .filter(o -> OPEN.contains(o.getStatus().name())).count();
    }

    public long openDisputes() {
        return disputes.countByStatus("OPEN");
    }

    /** A review, for a report about it: the brand's name and the comment. */
    public record ReviewFacts(String brandName, String comment) {}

    @Transactional(readOnly = true)
    public Optional<ReviewFacts> review(String publicId) {
        return reviews.findByPublicId(publicId).map(r -> new ReviewFacts(r.getBrandName(), r.getComment()));
    }

    /** Ids of every order the user takes part in. */
    @Transactional(readOnly = true)
    public List<Long> idsOf(Long userId) {
        return java.util.stream.Stream.concat(orders.findByBrandUserId(userId).stream(), orders.findByCreatorUserId(userId).stream()).map(Order::getId).distinct().toList();
    }
}
