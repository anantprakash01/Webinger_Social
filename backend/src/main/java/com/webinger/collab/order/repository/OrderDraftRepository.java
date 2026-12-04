package com.webinger.collab.order.repository;

import com.webinger.collab.order.domain.OrderDraft;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderDraftRepository extends JpaRepository<OrderDraft, Long> {
    List<OrderDraft> findByOrderIdOrderByIdDesc(Long orderId);

    Optional<OrderDraft> findByPublicIdAndOrderId(String publicId, Long orderId);

    boolean existsByOrderIdAndStatus(Long orderId, String status);
}
