package com.webinger.collab.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
    Page<AuditLog> findAllByOrderByCreatedAtDescIdDesc(Pageable page);

    Page<AuditLog> findByActionOrderByCreatedAtDescIdDesc(String action, Pageable page);
}
