package com.webinger.collab.order.repository;

import com.webinger.collab.order.domain.DisputeEvidence;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DisputeEvidenceRepository extends JpaRepository<DisputeEvidence, Long> {
    List<DisputeEvidence> findByDisputeIdOrderByIdAsc(Long disputeId);

    List<DisputeEvidence> findByDisputeIdInOrderByIdAsc(Collection<Long> disputeIds);

    long countByDisputeIdAndSide(Long disputeId, String side);
}
