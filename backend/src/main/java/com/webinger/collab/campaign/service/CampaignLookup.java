package com.webinger.collab.campaign.service;

import com.webinger.collab.campaign.domain.Campaign;
import com.webinger.collab.campaign.repository.CampaignRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only campaign facts for the order module (OrderDetail.campaignId), without a dependency cycle. */
@Service
public class CampaignLookup {
    private final CampaignRepository campaigns;

    public CampaignLookup(CampaignRepository campaigns) {
        this.campaigns = campaigns;
    }

    @Transactional(readOnly = true)
    public String publicIdOf(Long campaignId) {
        return campaigns.findById(campaignId).map(Campaign::getPublicId).orElse(null);
    }
}
