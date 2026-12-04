package com.webinger.collab.campaign.repository;

import com.webinger.collab.campaign.domain.CampaignApplication;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CampaignApplicationRepository extends JpaRepository<CampaignApplication, Long> {
    Optional<CampaignApplication> findByPublicId(String publicId);

    List<CampaignApplication> findByCampaignId(Long campaignId);

    List<CampaignApplication> findByCampaignIdIn(Collection<Long> campaignIds);

    List<CampaignApplication> findByCreatorUserId(Long creatorUserId);

    Optional<CampaignApplication> findByCampaignIdAndCreatorUserId(Long campaignId, Long creatorUserId);
}
