package com.webinger.collab.order.repository;

import com.webinger.collab.order.domain.Dispute;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DisputeRepository extends JpaRepository<Dispute, Long> {
    Optional<Dispute> findByOrderId(Long orderId);

    long countByStatus(String status);

    Optional<Dispute> findByPublicId(String publicId);

    List<Dispute> findAllByOrderByIdAsc();

    List<Dispute> findByStatusOrderByIdAsc(String status);

    List<Dispute> findByStatusAndResolvedAtGreaterThanEqual(String status, Instant since);

    List<Dispute> findByCreatedAtGreaterThanEqual(Instant since);
}
