package com.webinger.collab.order.service;

import com.webinger.collab.order.domain.Order;
import com.webinger.collab.order.repository.OrderRepository;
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

    public OrderLookup(OrderRepository orders, com.webinger.collab.order.repository.BrandReviewRepository brandReviews) {
        this.orders = orders;
        this.brandReviews = brandReviews;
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

    /** Ids of every order the user takes part in. */
    @Transactional(readOnly = true)
    public List<Long> idsOf(Long userId) {
        return java.util.stream.Stream.concat(orders.findByBrandUserId(userId).stream(), orders.findByCreatorUserId(userId).stream()).map(Order::getId).distinct().toList();
    }
}
