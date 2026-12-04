package com.webinger.collab.plan.repository;

import com.webinger.collab.plan.domain.Subscription;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SubscriptionRepository extends JpaRepository<Subscription, Long> {
    Optional<Subscription> findByBrandUserId(Long brandUserId);

    List<Subscription> findByPeriodEndLessThanEqual(Instant at);
}
