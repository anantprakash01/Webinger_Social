package com.webinger.collab.dev;

import com.webinger.collab.brand.domain.BrandProfile;
import com.webinger.collab.brand.repository.BrandProfileRepository;
import com.webinger.collab.campaign.domain.Campaign;
import com.webinger.collab.campaign.domain.CampaignApplication;
import com.webinger.collab.campaign.repository.CampaignApplicationRepository;
import com.webinger.collab.campaign.repository.CampaignRepository;
import com.webinger.collab.common.Ulid;
import com.webinger.collab.user.domain.Role;
import com.webinger.collab.user.domain.User;
import com.webinger.collab.user.domain.UserStatus;
import com.webinger.collab.user.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Demo campaigns (app.demo=true), as in the mock's seed/engagement.ts: three more invented brands (Copperleaf on Pro,
 * Tidewell on Premium), Saltbay's open "Spring home refresh" with applications (Leo's among them) and a closed one,
 * and open campaigns from the other brands. Prices are the mock's, in paise.
 */
class CampaignDemoData {
    private final UserRepository users;
    private final BrandProfileRepository brands;
    private final CampaignRepository campaigns;
    private final CampaignApplicationRepository applications;

    CampaignDemoData(UserRepository users, BrandProfileRepository brands, CampaignRepository campaigns, CampaignApplicationRepository applications) {
        this.users = users;
        this.brands = brands;
        this.campaigns = campaigns;
        this.applications = applications;
    }

    private record Brand(String key, String name, String person, String industry, String state, String plan) {}

    private static final List<Brand> BRANDS = List.of(new Brand("copperleaf", "Copperleaf Candles", "Nisha Rao", "HOME", "MH", "PRO"),
            new Brand("tidewell", "Tidewell Swim", "Farhan Qureshi", "FASHION", "GA", "PREMIUM"), new Brand("orbitfit", "Orbitfit Gear", "Harpreet Sandhu", "HEALTH", "DL", "FREE"));

    private static final List<String> PITCHES = List.of(
            "My audience is mostly renters who love small home upgrades — this fits right in with my weekly “corner makeover” series.",
            "I post three times a week and my saves-to-views ratio is high for product content. Happy to send past examples.",
            "I have worked with two similar brands this year; both reposted my content as ads. I can turn this around quickly.",
            "This matches my audience perfectly. I can film outdoors with natural light and include a discount code mention.");

    void seed(User saltbay, User leo, String passwordHash, Instant now) {
        Map<String, Long> brandIds = new java.util.HashMap<>(Map.of("saltbay", saltbay.getId()));
        Instant joined = now.minus(Duration.ofHours(2000));
        for (Brand b : BRANDS) {
            User u = new User();
            u.setPublicId(Ulid.next(joined.toEpochMilli()));
            u.setEmail(b.key() + "@brands.demo.test");
            u.setName(b.person());
            u.setRole(Role.BRAND);
            u.setStatus(UserStatus.ACTIVE);
            u.setPasswordHash(passwordHash);
            u.setEmailVerifiedAt(joined);
            u.setCreatedAt(joined);
            u.setUpdatedAt(joined);
            users.save(u);
            BrandProfile p = new BrandProfile();
            p.setUserId(u.getId());
            p.setCompanyName(b.name());
            p.setWebsite("https://" + b.key() + ".example.com");
            p.setIndustry(b.industry());
            p.setCountry("IN");
            p.setState(b.state());
            p.setPlan(b.plan());
            p.setCreatedAt(joined);
            p.setUpdatedAt(joined);
            brands.save(p);
            brandIds.put(b.key(), u.getId());
        }
        List<Long> approved = new ArrayList<>();
        for (String username : List.of("anayabeauty", "kabirfits", "meeracooks", "rohantech", "priyatravels")) {
            users.findByEmail(username + "@creators.demo.test").ifPresent(u -> approved.add(u.getId()));
        }
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);

        Campaign spring = campaign(brandIds.get("saltbay"), "Spring home refresh",
                "We are launching a linen and ceramics collection for spring. Show one product in a real room makeover, with natural light and no other brands in shot. Mention the free returns.",
                List.of("INSTAGRAM", "TIKTOK"), List.of("HOME", "LIFESTYLE"), List.of("1 Reel or TikTok (30–60 s)", "3 Story frames with link"), 2_400_000, today.plusDays(18), "OPEN",
                now, 96);
        for (int i = 0; i < 3; i++) apply(spring, approved.get(i), PITCHES.get(i), (22_000 + i * 4_000) * 80L, 7 + i, "PENDING", now, 80 - i * 15);
        apply(spring, leo.getId(), "My desk-and-home audience loves practical upgrades. I can style the ceramics in my workspace tour and a TikTok.", 2_240_000, 8, "PENDING", now,
                30);

        campaign(brandIds.get("saltbay"), "Holiday gift guide 2026", "Feature our best-selling candle trio and mugs in a holiday gift guide. Cosy, warm, evening light.",
                List.of("INSTAGRAM", "YOUTUBE"), List.of("HOME", "LIFESTYLE"), List.of("Gift guide feature (feed post or video segment)"), 2_000_000, today.minusDays(10), "CLOSED",
                now, 900);

        Campaign desk = campaign(brandIds.get("orbitfit"), "Home workout corner",
                "Show how our foldable resistance kit fits a small flat. We want honest, practical content — set-up time, storage, one short routine.",
                List.of("TIKTOK", "YOUTUBE", "INSTAGRAM"), List.of("FITNESS", "TECH", "LIFESTYLE"), List.of("1 TikTok or Reel", "1 YouTube Short"), 3_200_000, today.plusDays(25),
                "OPEN", now, 60);
        apply(desk, leo.getId(), "I already film in a small flat setup and my tech audience asks about home fitness gear often. Two short videos in one week.", 3_040_000, 7,
                "PENDING", now, 20);
        apply(desk, approved.get(3), PITCHES.get(2), 2_800_000, 10, "PENDING", now, 40);
        apply(desk, approved.get(4), PITCHES.get(3), 3_200_000, 10, "PENDING", now, 30);

        campaign(brandIds.get("tidewell"), "Summer swim drop — UGC",
                "We need ad-ready vertical videos of our recycled-fabric swimwear at the beach or pool. Three hooks per video. Usage rights for 6 months.",
                List.of("UGC", "TIKTOK"), List.of("FASHION", "TRAVEL", "SUSTAINABILITY"), List.of("1 UGC video with 3 hooks", "9:16 and 1:1 exports"), 1_600_000, today.plusDays(12),
                "OPEN", now, 120);
        Campaign candles = campaign(brandIds.get("copperleaf"), "Slow evenings candle stories",
                "Cosy evening routine content featuring one of our soy candles. Calm, slow, no fast cuts.", List.of("INSTAGRAM"), List.of("HOME", "WELLNESS"),
                List.of("3 Story frames", "1 feed photo"), 1_200_000, today.plusDays(30), "OPEN", now, 200);
        apply(candles, leo.getId(), "Evening desk wind-down routines are a regular series on my channel; a candle fits naturally.", 1_280_000, 5, "REJECTED", now, 150);
        campaign(brandIds.get("copperleaf"), "Autumn scent launch", "Unboxing and first impressions of our three new autumn scents. Honest reactions welcome.",
                List.of("YOUTUBE", "TIKTOK"), List.of("HOME", "LIFESTYLE"), List.of("1 unboxing video (45–90 s)"), 1_440_000, today.plusDays(9), "OPEN", now, 48);
    }

    private Campaign campaign(Long brandUserId, String title, String brief, List<String> platforms, List<String> niches, List<String> deliverables, long budget,
            LocalDate deadline, String status, Instant now, int createdHoursAgo) {
        Instant created = now.minus(Duration.ofHours(createdHoursAgo));
        Campaign c = new Campaign();
        c.setPublicId(Ulid.next(created.toEpochMilli()));
        c.setBrandUserId(brandUserId);
        c.setTitle(title);
        c.setBrief(brief);
        c.setPlatforms(new ArrayList<>(platforms));
        c.setNiches(new ArrayList<>(niches));
        c.setDeliverables(new ArrayList<>(deliverables));
        c.setBudgetPerCreatorCents(budget);
        c.setDeadline(deadline);
        c.setStatus(status);
        c.setCreatedAt(created);
        c.setClosedAt("CLOSED".equals(status) ? created.plus(Duration.ofHours(200)) : null);
        return campaigns.save(c);
    }

    private void apply(Campaign c, Long creatorUserId, String pitch, long priceCents, int days, String status, Instant now, int hoursAgo) {
        Instant at = now.minus(Duration.ofHours(hoursAgo));
        CampaignApplication a = new CampaignApplication();
        a.setPublicId(Ulid.next(at.toEpochMilli()));
        a.setCampaignId(c.getId());
        a.setCreatorUserId(creatorUserId);
        a.setPitch(pitch);
        a.setPriceCents(priceCents);
        a.setDeliveryDays(days);
        a.setStatus(status);
        a.setCreatedAt(at);
        a.setDecidedAt("PENDING".equals(status) ? null : at.plus(Duration.ofHours(20)));
        applications.save(a);
    }
}
