package com.webinger.collab.order.repository;

import com.webinger.collab.order.domain.OrderShipment;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderShipmentRepository extends JpaRepository<OrderShipment, Long> {}
