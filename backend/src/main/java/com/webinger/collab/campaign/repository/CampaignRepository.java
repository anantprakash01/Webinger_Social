package com.webinger.collab.campaign.repository;

import com.webinger.collab.campaign.domain.Campaign;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CampaignRepository extends JpaRepository<Campaign, Long> {
    Optional<Campaign> findByPublicId(String publicId);

    List<Campaign> findByBrandUserIdOrderByCreatedAtDesc(Long brandUserId);

    List<Campaign> findByStatusOrderByCreatedAtDesc(String status);

    List<Campaign> findByIdInOrderByCreatedAtDesc(Collection<Long> ids);
}
