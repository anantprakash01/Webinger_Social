package com.webinger.collab.admin.repository;

import com.webinger.collab.admin.domain.Report;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReportRepository extends JpaRepository<Report, Long> {
    Optional<Report> findByPublicId(String publicId);

    long countByStatus(String status);

    boolean existsByReporterIdAndTargetTypeAndTargetIdAndStatus(Long reporterId, String targetType, String targetId, String status);

    List<Report> findAllByOrderByCreatedAtDesc();
}
