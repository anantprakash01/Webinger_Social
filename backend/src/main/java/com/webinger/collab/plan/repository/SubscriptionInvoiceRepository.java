package com.webinger.collab.plan.repository;

import com.webinger.collab.plan.domain.SubscriptionInvoice;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SubscriptionInvoiceRepository extends JpaRepository<SubscriptionInvoice, Long> {
    List<SubscriptionInvoice> findByBrandUserIdOrderByCreatedAtDescIdDesc(Long brandUserId);
}
