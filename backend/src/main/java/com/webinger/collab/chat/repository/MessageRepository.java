package com.webinger.collab.chat.repository;

import com.webinger.collab.chat.domain.Message;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MessageRepository extends JpaRepository<Message, Long> {
    List<Message> findByConversationIdOrderByIdAsc(Long conversationId);

    List<Message> findByConversationIdAndIdGreaterThanOrderByIdAsc(Long conversationId, Long afterId);

    Optional<Message> findByPublicIdAndConversationId(String publicId, Long conversationId);

    Optional<Message> findFirstByConversationIdOrderByIdDesc(Long conversationId);

    Optional<Message> findByPublicId(String publicId);

    List<Message> findBySenderUserIdOrderByIdAsc(Long senderUserId);

    long countByConversationIdAndSenderUserIdNotAndReadAtIsNull(Long conversationId, Long viewerId);

    @Query("select m.conversationId, count(m) from Message m where m.conversationId in :ids and m.senderUserId <> :viewer and m.readAt is null group by m.conversationId")
    List<Object[]> unreadCounts(@Param("ids") Collection<Long> conversationIds, @Param("viewer") Long viewerId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Message m set m.readAt = :at where m.conversationId = :c and m.senderUserId <> :viewer and m.readAt is null")
    int markRead(@Param("c") Long conversationId, @Param("viewer") Long viewerId, @Param("at") Instant at);
}
