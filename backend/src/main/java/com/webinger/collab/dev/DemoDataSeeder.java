package com.webinger.collab.dev;

import com.webinger.collab.brand.domain.BrandProfile;
import com.webinger.collab.brand.repository.BrandProfileRepository;
import com.webinger.collab.creator.domain.CreatorProfile;
import com.webinger.collab.creator.repository.CreatorProfileRepository;
import com.webinger.collab.creator.repository.PackageRepository;
import com.webinger.collab.creator.repository.PayoutAccountRepository;
import com.webinger.collab.creator.repository.PortfolioItemRepository;
import com.webinger.collab.creator.repository.SocialAccountRepository;
import com.webinger.collab.order.service.OrderService;
import com.webinger.collab.payment.service.PaymentService;
import com.webinger.collab.payout.service.PayoutService;
import com.webinger.collab.user.domain.Role;
import com.webinger.collab.user.domain.User;
import com.webinger.collab.user.domain.UserStatus;
import com.webinger.collab.user.repository.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Demo accounts (app.demo=true only): the same people, emails, password and ids as the frontend's mock
 * (frontend/src/api/mock/db.ts SEED_IDS, demo.ts), so the demo login picker works against this API.
 * Invented people and companies only (convention 9). Runs once: skipped when the accounts exist.
 */
@Component
@ConditionalOnProperty(prefix = "app", name = "demo", havingValue = "true")
public class DemoDataSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    public static final String DEMO_PASSWORD = "demo1234";

    private final UserRepository users;
    private final BrandProfileRepository brands;
    private final CreatorProfileRepository creators;
    private final PasswordEncoder passwords;
    private final Clock clock;
    private final CreatorDemoData creatorData;
    private final OrderDemoData orderData;
    private final PayoutService payoutService;
    private final CampaignDemoData campaignData;
    private final AdminDemoData adminData;
    private final DisputeDemoData disputeData;
    private final com.webinger.collab.plan.service.PlanService plans;
    private final com.webinger.collab.promo.service.PromoService promos;
    private final PackageRepository packages;

    public DemoDataSeeder(UserRepository users, BrandProfileRepository brands, CreatorProfileRepository creators, PasswordEncoder passwords, Clock clock,
            SocialAccountRepository socials, PackageRepository packages, PortfolioItemRepository portfolio, PayoutAccountRepository payouts, OrderService orders,
            PaymentService payments, PayoutService payoutService,
            com.webinger.collab.chat.service.ChatService chat, com.webinger.collab.campaign.repository.CampaignRepository campaignRepo,
            com.webinger.collab.campaign.repository.CampaignApplicationRepository applicationRepo, com.webinger.collab.admin.repository.ReportRepository reportRepo,
            com.webinger.collab.order.repository.DisputeRepository disputeRepo, com.webinger.collab.order.repository.DisputeEvidenceRepository evidenceRepo,
            com.webinger.collab.plan.service.PlanService plans, com.webinger.collab.promo.service.PromoService promos) {
        this.promos = promos;
        this.plans = plans;
        this.disputeData = new DisputeDemoData(disputeRepo, evidenceRepo);
        this.adminData = new AdminDemoData(reportRepo);
        this.campaignData = new CampaignDemoData(users, brands, campaignRepo, applicationRepo);
        this.payoutService = payoutService;
        this.users = users;
        this.brands = brands;
        this.creators = creators;
        this.passwords = passwords;
        this.clock = clock;
        this.packages = packages;
        this.creatorData = new CreatorDemoData(users, creators, socials, packages, portfolio, payouts);
        this.orderData = new OrderDemoData(orders, payments, chat);
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (users.existsByEmail("brand@demo.test")) return;
        Instant at = clock.instant().minus(Duration.ofDays(30));
        String hash = passwords.encode(DEMO_PASSWORD);

        User maya = user("01JD0000000000000000BRAND1", "brand@demo.test", "Maya Iyer", Role.BRAND, true, hash, at);
        brand(maya, "Saltbay Supply Co.", "https://saltbay.example.com", "HOME", "KA", "29AAACS1234B1Z9", at);
        User theo = user("01JD0000000000000000BRAND2", "unverified@demo.test", "Theo Pinto", Role.BRAND, false, hash, at);
        brand(theo, "Fernhill Tea House", null, "FOOD", "WB", null, at);
        User leo = user("01JD000000000000000CREATR1", "creator@demo.test", "Leo Fernandes", Role.CREATOR, true, hash, at);
        CreatorProfile leoProfile = creator(leo, "leomakes", "APPROVED", "ENABLED", at);
        creatorData.leo(leoProfile, clock.instant());
        User ivy = user("01JD000000000000000CREATR2", "newcreator@demo.test", "Ivy Mathew", Role.CREATOR, true, hash, at);
        creator(ivy, null, "DRAFT", "NOT_STARTED", at);
        User sam = user("01JD0000000000000000ADMIN1", "admin@demo.test", "Sam Mehta", Role.ADMIN, true, hash, at);
        creatorData.catalogue(hash, clock.instant());
        String maskedMessage = orderData.seed(maya, leo, sam, leoProfile, packages.findByCreatorId(leoProfile.getId()), clock.instant());
        disputeData.seed();
        payoutService.startWeeklySchedule(clock.instant());
        campaignData.seed(maya, leo, hash, clock.instant());
        // Plans (v3.2), as in the mock's seed/growth.ts: Copperleaf on Pro (monthly, renews in about 6 days), Tidewell on Premium (yearly).
        Instant today = clock.instant();
        users.findByEmail("copperleaf@brands.demo.test").ifPresent(u -> plans.seedSubscription(u.getId(), "PRO", "MONTHLY", today.minus(Duration.ofDays(55)), 2, "UPI · nisha@okaxis"));
        users.findByEmail("tidewell@brands.demo.test").ifPresent(u -> plans.seedSubscription(u.getId(), "PREMIUM", "YEARLY", today.minus(Duration.ofDays(100)), 1, "Visa •••• 4242"));
        // Finance (v3.4), as in the mock's seed/growth.ts: a creator other than Leo with money released to them; the bank
        // rejected last week's payout, the money is back in the balance, and the account is verified again.
        User orbitfit = users.findByEmail("orbitfit@brands.demo.test").orElse(null);
        CreatorProfile kabir = creators.findByUsername("kabirfits").orElse(null);
        if (orbitfit != null && kabir != null) {
            User kabirUser = users.findById(kabir.getUserId()).orElseThrow();
            orderData.seedCompleted(orbitfit, kabirUser, kabir, packages.findByCreatorId(kabir.getId()).getFirst(), today);
            payoutService.seedFailedPayout(kabir.getUserId(), today.minus(Duration.ofDays(6)),
                    "Bank rejected the transfer: account closed. The creator has since added a new account.");
        }
        // Promo codes and referrals (v3.3), as in the mock's seed/growth.ts.
        promos.seedDemo(maya, leo, users.findByEmail("copperleaf@brands.demo.test").orElse(null), theo, ivy, today);
        adminData.seed(maya, leo, sam, maskedMessage, "anayabeauty", clock.instant());
        log.info("Demo accounts created (password {}): brand@demo.test, unverified@demo.test, creator@demo.test, newcreator@demo.test, admin@demo.test, "
                + "plus {} invented creators (<username>@creators.demo.test)", DEMO_PASSWORD, CreatorDemoData.PEOPLE.size());
    }

    private User user(String id, String email, String name, Role role, boolean verified, String hash, Instant at) {
        User u = new User();
        u.setPublicId(id);
        u.setEmail(email);
        u.setName(name);
        u.setRole(role);
        u.setStatus(UserStatus.ACTIVE);
        u.setPasswordHash(hash);
        u.setEmailVerifiedAt(verified ? at : null);
        u.setCreatedAt(at);
        u.setUpdatedAt(at);
        return users.save(u);
    }

    private void brand(User u, String company, String website, String industry, String state, String gstin, Instant at) {
        BrandProfile b = new BrandProfile();
        b.setUserId(u.getId());
        b.setCompanyName(company);
        b.setWebsite(website);
        b.setIndustry(industry);
        b.setCountry("IN");
        b.setState(state);
        b.setGstin(gstin);
        b.setCreatedAt(at);
        b.setUpdatedAt(at);
        brands.save(b);
    }

    private CreatorProfile creator(User u, String username, String vetting, String payout, Instant at) {
        CreatorProfile p = new CreatorProfile();
        p.setUserId(u.getId());
        p.setUsername(username);
        p.setDisplayName(u.getName());
        p.setVettingStatus(vetting);
        p.setPayoutStatus(payout);
        p.setCreatedAt(at);
        p.setUpdatedAt(at);
        return creators.save(p);
    }
}
