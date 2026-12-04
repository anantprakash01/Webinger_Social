package com.webinger.collab.order.repository;

import com.webinger.collab.order.domain.OrderExtension;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderExtensionRepository extends JpaRepository<OrderExtension, Long> {
    Optional<OrderExtension> findFirstByOrderIdOrderByIdDesc(Long orderId);

    Optional<OrderExtension> findFirstByOrderIdAndStatus(Long orderId, String status);
}
