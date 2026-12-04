package com.webinger.collab.chat.repository;

import com.webinger.collab.chat.domain.Conversation;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ConversationRepository extends JpaRepository<Conversation, Long> {
    Optional<Conversation> findByPublicId(String publicId);

    Optional<Conversation> findByOrderId(Long orderId);

    Optional<Conversation> findFirstByOrderIdIsNullAndBrandUserIdAndCreatorUserId(Long brandUserId, Long creatorUserId);

    /** Inquiries a brand started since `since`, oldest first (the plan's rolling allowance). */
    List<Conversation> findByOrderIdIsNullAndBrandUserIdAndCreatedAtGreaterThanEqualOrderByCreatedAtAsc(Long brandUserId, Instant since);

    /** The user's conversations: their orders' threads and their inquiries. */
    @Query("select c from Conversation c where (c.orderId is null and (c.brandUserId = :user or c.creatorUserId = :user)) or c.orderId in :orderIds")
    List<Conversation> mine(@Param("user") Long userId, @Param("orderIds") Collection<Long> orderIds);
}
