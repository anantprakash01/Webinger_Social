package com.webinger.collab.notification.repository;

import com.webinger.collab.notification.domain.NotificationPrefs;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationPrefsRepository extends JpaRepository<NotificationPrefs, Long> {}
