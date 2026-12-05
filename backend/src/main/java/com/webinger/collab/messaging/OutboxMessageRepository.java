package com.webinger.collab.messaging;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboxMessageRepository extends JpaRepository<OutboxMessage, Long> {
    List<OutboxMessage> findTop50ByOrderByIdDesc();

    List<OutboxMessage> findTop50ByToAddressOrderByIdDesc(String toAddress);

    long countByStatusAndChannel(String status, String channel);

    /** Emails waiting to go out, oldest first. */
    @org.springframework.data.jpa.repository.Query("select m from OutboxMessage m where m.status = 'PENDING' and m.channel = 'EMAIL' "
            + "and (m.nextAttemptAt is null or m.nextAttemptAt <= :now) order by m.id")
    List<OutboxMessage> dueEmails(@org.springframework.data.repository.query.Param("now") java.time.Instant now, org.springframework.data.domain.Pageable page);
}
