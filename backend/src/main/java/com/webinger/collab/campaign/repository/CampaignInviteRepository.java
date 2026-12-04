package com.webinger.collab.campaign.repository;

import com.webinger.collab.campaign.domain.CampaignInvite;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CampaignInviteRepository extends JpaRepository<CampaignInvite, Long> {
    Optional<CampaignInvite> findByPublicId(String publicId);

    List<CampaignInvite> findByCampaignIdOrderByCreatedAtDesc(Long campaignId);

    List<CampaignInvite> findByCreatorUserId(Long creatorUserId);

    Optional<CampaignInvite> findByCampaignIdAndCreatorUserId(Long campaignId, Long creatorUserId);
}
