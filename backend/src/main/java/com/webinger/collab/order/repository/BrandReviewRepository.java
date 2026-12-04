package com.webinger.collab.order.repository;

import com.webinger.collab.order.domain.BrandReview;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BrandReviewRepository extends JpaRepository<BrandReview, Long> {
    Optional<BrandReview> findByOrderId(Long orderId);

    List<BrandReview> findByBrandUserIdIn(Collection<Long> brandUserIds);
}
