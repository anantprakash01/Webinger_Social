package com.webinger.collab.campaign.web;

import com.webinger.collab.campaign.service.CampaignService;
import com.webinger.collab.campaign.service.CampaignService.AcceptInput;
import com.webinger.collab.campaign.service.CampaignService.ApplicationDto;
import com.webinger.collab.campaign.service.CampaignService.ApplicationInput;
import com.webinger.collab.campaign.service.CampaignService.CampaignInput;
import com.webinger.collab.campaign.service.CampaignService.Detail;
import com.webinger.collab.campaign.service.CampaignService.InviteDto;
import com.webinger.collab.campaign.service.CampaignService.InviteInput;
import com.webinger.collab.campaign.service.CampaignService.Page;
import com.webinger.collab.campaign.service.CampaignService.ReasonInput;
import com.webinger.collab.order.web.OrderDtos.Created;
import com.webinger.collab.security.AuthUser;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Campaigns (FR-40 – FR-43): campaigns, applications (accepting one places an order) and invites. */
@RestController
public class CampaignController {
    private final CampaignService campaigns;

    public CampaignController(CampaignService campaigns) {
        this.campaigns = campaigns;
    }

    @GetMapping("/campaigns")
    public Page list(@AuthenticationPrincipal AuthUser me, @RequestParam Map<String, String> q) {
        return campaigns.list(me, q);
    }

    @PostMapping("/campaigns")
    @ResponseStatus(HttpStatus.CREATED)
    public Detail create(@AuthenticationPrincipal AuthUser me, @RequestBody CampaignInput body) {
        return campaigns.create(me, body);
    }

    @GetMapping("/campaigns/{id}")
    public Detail get(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        return campaigns.get(me, id);
    }

    @PostMapping("/campaigns/{id}/close")
    public Detail close(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        return campaigns.close(me, id);
    }

    @PostMapping("/campaigns/{id}/applications")
    @ResponseStatus(HttpStatus.CREATED)
    public ApplicationDto apply(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @RequestBody ApplicationInput body) {
        return campaigns.apply(me, id, body);
    }

    @PostMapping("/campaigns/{id}/invites")
    @ResponseStatus(HttpStatus.CREATED)
    public InviteDto invite(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @RequestBody InviteInput body) {
        return campaigns.invite(me, id, body);
    }

    @PostMapping("/applications/{id}/accept")
    @ResponseStatus(HttpStatus.CREATED)
    public Created accept(@AuthenticationPrincipal AuthUser me, @RequestHeader(name = "Idempotency-Key", required = false) String key, @PathVariable String id,
            @RequestBody(required = false) AcceptInput body) {
        return campaigns.accept(me, key, id, body);
    }

    @PostMapping("/applications/{id}/reject")
    public ApplicationDto reject(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @RequestBody(required = false) ReasonInput body) {
        return campaigns.reject(me, id, body);
    }

    @PostMapping("/applications/{id}/withdraw")
    public ApplicationDto withdraw(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        return campaigns.withdraw(me, id);
    }

    @PostMapping("/invites/{id}/decline")
    public InviteDto declineInvite(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        return campaigns.declineInvite(me, id);
    }
}
