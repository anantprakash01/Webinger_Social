package com.webinger.collab.campaign;

import static org.assertj.core.api.Assertions.assertThat;

import com.webinger.collab.support.ApiTest;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Campaigns (FR-40 – FR-43) and creators' reviews of brands (v2.5), ported from the campaign cases in
 * frontend/src/api/mock/handlers/engagement.test.ts and the invite and brand-review cases in retention.test.ts.
 */
class CampaignApiTest extends ApiTest {
    static final AtomicInteger KEYS = new AtomicInteger();

    static String key() {
        return "campaign-key-" + KEYS.incrementAndGet();
    }

    static long num(Object o) {
        return ((Number) o).longValue();
    }

    @SuppressWarnings("unchecked")
    static <T> List<T> list(Res r, String path) {
        return (List<T>) r.get(path);
    }

    Res expect(Res r, int status, String code) {
        assertThat(r.status()).as(r.body()).isEqualTo(status);
        if (code != null) assertThat(r.code()).isEqualTo(code);
        return r;
    }

    void asBrand() throws Exception {
        login("brand@demo.test", DEMO_PASSWORD);
    }

    void asLeo() throws Exception {
        login("creator@demo.test", DEMO_PASSWORD);
    }

    static String inDays(int d) {
        return LocalDate.now(ZoneOffset.UTC).plusDays(d).toString();
    }

    static String campaign(String overrides) {
        String base = "{\"title\":\"Cosy autumn mugs\",\"brief\":\"Show our new stoneware mugs in a calm morning routine, natural light only.\","
                + "\"platforms\":[\"INSTAGRAM\"],\"niches\":[\"HOME\"],\"deliverables\":[\"1 Reel\"],\"budgetPerCreatorCents\":2000000,\"deadline\":\"" + inDays(20) + "\"";
        return base + (overrides.isEmpty() ? "" : "," + overrides) + "}";
    }

    static final String PITCH = "{\"pitch\":\"My audience loves cosy home content and I post evening routines weekly.\",\"priceCents\":1900000,\"deliveryDays\":6}";

    /** Opens a payment session for `total` and pays it in the simulated Checkout; returns the proof. */
    String pay(long total) throws Exception {
        String session = call("POST", "/payments/sessions", "{\"purpose\":\"ORDER\",\"amountCents\":" + total + "}").str("$.id");
        Res paid = call("POST", "/dev/razorpay/pay", "{\"sessionId\":\"" + session + "\",\"method\":\"UPI\",\"vpa\":\"success@razorpay\"}");
        return "{\"sessionId\":\"" + session + "\",\"razorpayPaymentId\":\"" + paid.str("$.razorpayPaymentId") + "\",\"razorpaySignature\":\"" + paid.str("$.razorpaySignature")
                + "\"}";
    }

    String springId() throws Exception {
        asBrand();
        return list(call("GET", "/campaigns", null), "$.content[?(@.title == 'Spring home refresh')].id").getFirst().toString();
    }

    @Test
    void aBrandSeesItsOwnCampaignsACreatorSeesOpenOnesFromEveryBrand() throws Exception {
        asBrand();
        Res mine = expect(call("GET", "/campaigns", null), 200, null);
        assertThat(list(mine, "$.content")).hasSize(2);
        assertThat(list(mine, "$.content[*].status")).contains("CLOSED");
        assertThat(list(mine, "$.content[?(@.title == 'Spring home refresh')].applicationCount")).containsExactly(4);
        asLeo();
        Res open = call("GET", "/campaigns", null);
        assertThat(list(open, "$.content[*].open")).allMatch(Boolean.TRUE::equals);
        assertThat(list(open, "$.content[*].brand.name").stream().distinct().count()).isGreaterThan(2);
        assertThat(list(open, "$.content[*].myApplication.status")).contains("PENDING");
        assertThat(list(open, "$.content[*].applicationCount")).allMatch(c -> ((Number) c).intValue() == 0); // only the owner sees counts
        assertThat(list(open, "$.content[?(@.brand.name == 'Tidewell Swim')].brandPlan")).containsExactly("PREMIUM");
        List<List<String>> ugc = list(call("GET", "/campaigns?platform=UGC", null), "$.content[*].platforms");
        assertThat(ugc).isNotEmpty().allMatch(p -> p.contains("UGC"));
        assertThat(list(call("GET", "/campaigns?applied=true", null), "$.content[*].title")).contains("Spring home refresh", "Home workout corner", "Slow evenings candle stories");
    }

    @Test
    void validatesANewCampaign() throws Exception {
        asBrand();
        Res e = expect(call("POST", "/campaigns", campaign("\"title\":\"x\",\"budgetPerCreatorCents\":40000,\"deadline\":\"" + inDays(400) + "\",\"niches\":[]")), 422,
                "VALIDATION_FAILED");
        assertThat(list(e, "$.errors[*].field")).containsExactlyInAnyOrder("budgetPerCreatorCents", "deadline", "niches", "title");
        assertThat(list(e, "$.errors[*].message")).contains("Choose a date between tomorrow and 180 days from now.", "The minimum is ₹500.");
        expect(call("POST", "/campaigns", campaign("\"deadline\":\"" + inDays(0) + "\"")), 422, null);
        Res c = expect(call("POST", "/campaigns", campaign("")), 201, null);
        assertThat(c.str("$.status")).isEqualTo("OPEN");
        assertThat((Boolean) c.get("$.open")).isTrue();
        assertThat(list(c, "$.applications")).isEmpty();
        assertThat(num(c.get("$.applicationCount"))).isZero();
        assertThat(c.str("$.deadline")).isEqualTo(inDays(20));
        login("unverified@demo.test", DEMO_PASSWORD);
        expect(call("POST", "/campaigns", campaign("")), 403, "EMAIL_NOT_VERIFIED");
        asLeo();
        expect(call("POST", "/campaigns", campaign("")), 403, "ROLE_NOT_ALLOWED");
    }

    @Test
    void approvedCreatorsApplyOnceDraftsCannot() throws Exception {
        asBrand();
        String c = call("POST", "/campaigns", campaign("")).str("$.id");
        asLeo();
        Res bad = expect(call("POST", "/campaigns/" + c + "/applications", "{\"pitch\":\"short\",\"priceCents\":40000,\"deliveryDays\":0}"), 422, null);
        assertThat(list(bad, "$.errors[*].field")).containsExactlyInAnyOrder("pitch", "priceCents", "deliveryDays");
        Res a = expect(call("POST", "/campaigns/" + c + "/applications", PITCH), 201, null);
        assertThat(a.str("$.status")).isEqualTo("PENDING");
        assertThat(a.str("$.creator.username")).isEqualTo("leomakes");
        assertThat(a.str("$.reach.platform")).isEqualTo("TIKTOK");
        expect(call("POST", "/campaigns/" + c + "/applications", PITCH), 409, "ALREADY_APPLIED");
        expect(call("POST", "/applications/" + a.str("$.id") + "/withdraw", null), 200, null);
        Res again = expect(call("POST", "/campaigns/" + c + "/applications",
                "{\"pitch\":\"Re-applying after withdrawing with a better offer for you.\",\"priceCents\":1800000,\"deliveryDays\":5}"), 201, null);
        assertThat(again.str("$.id")).isEqualTo(a.str("$.id"));
        assertThat(num(again.get("$.priceCents"))).isEqualTo(1_800_000);
        login("newcreator@demo.test", DEMO_PASSWORD);
        expect(call("POST", "/campaigns/" + c + "/applications", PITCH), 403, "CREATOR_NOT_APPROVED");
        // The brand was told.
        asBrand();
        assertThat(list(call("GET", "/notifications", null), "$.content[*].type")).contains("NEW_APPLICATION");
        assertThat(num(call("GET", "/campaigns/" + c, null).get("$.applicationCount"))).isEqualTo(1);
    }

    @Test
    void acceptingAnApplicationPlacesAnOrderThroughTheNormalFlow() throws Exception {
        String spring = springId();
        Res detail = call("GET", "/campaigns/" + spring, null);
        String app = list(detail, "$.applications[?(@.creator.username == 'leomakes')].id").getFirst().toString();
        long price = num(list(detail, "$.applications[?(@.creator.username == 'leomakes')].priceCents").getFirst());
        long total = num(call("GET", "/orders/quote?creatorUsername=leomakes&priceCents=" + price, null).get("$.totalCents"));
        String k = key();
        Res res = expect(call("POST", "/applications/" + app + "/accept", "{\"note\":\"Please feature the grey mug.\",\"payment\":" + pay(total) + "}", k), 201, null);
        assertThat(res.str("$.status")).isEqualTo("PENDING_ACCEPTANCE");
        assertThat(num(res.get("$.priceCents"))).isEqualTo(price);
        assertThat(num(res.get("$.totalCents"))).isEqualTo(total);
        String orderId = res.str("$.orderId");
        // A retry with the same key returns the same order.
        assertThat(call("POST", "/applications/" + app + "/accept", "{\"payment\":null}", k).str("$.orderId")).isEqualTo(orderId);

        Res order = call("GET", "/orders/" + orderId, null);
        assertThat(order.str("$.kind")).isEqualTo("CAMPAIGN");
        assertThat(order.str("$.campaignId")).isEqualTo(spring);
        assertThat(order.str("$.title")).isEqualTo("Spring home refresh");
        assertThat(order.str("$.platform")).isEqualTo("TIKTOK"); // Leo's biggest account among the campaign's platforms
        assertThat(order.str("$.payment.status")).isEqualTo("AUTHORIZED");
        assertThat(order.str("$.brief.requirements")).contains("Please feature the grey mug.");
        assertThat(list(order, "$.deliverables")).containsExactly("1 Reel or TikTok (30–60 s)", "3 Story frames with link");
        Res app2 = call("GET", "/campaigns/" + spring, null);
        assertThat(list(app2, "$.applications[?(@.id == '" + app + "')].status")).containsExactly("ACCEPTED");
        assertThat(list(app2, "$.applications[?(@.id == '" + app + "')].orderId")).containsExactly(orderId);
        expect(call("POST", "/applications/" + app + "/accept", "{\"payment\":null}", key()), 409, "APPLICATION_DECIDED");

        asLeo();
        Res n = call("GET", "/notifications", null);
        assertThat(list(n, "$.content[?(@.type == 'APPLICATION_ACCEPTED')].link")).contains("/creator/orders/" + orderId);
        assertThat(expect(call("POST", "/orders/" + orderId + "/accept", null, key()), 200, null).str("$.status")).isEqualTo("IN_PROGRESS");
    }

    @Test
    void hiringNeedsAValidPaymentForTheExactTotal() throws Exception {
        String spring = springId();
        String app = list(call("GET", "/campaigns/" + spring, null), "$.applications[?(@.creator.username == 'leomakes')].id").getFirst().toString();
        expect(call("POST", "/applications/" + app + "/accept", "{\"payment\":" + pay(100_000) + "}", key()), 409, "AMOUNT_MISMATCH");
        expect(call("POST", "/applications/" + app + "/accept", "{}", key()), 422, "VALIDATION_FAILED");
        // Nothing changed.
        assertThat(list(call("GET", "/campaigns/" + spring, null), "$.applications[?(@.id == '" + app + "')].status")).containsExactly("PENDING");
        asLeo();
        expect(call("POST", "/applications/" + app + "/accept", "{}", key()), 403, "ROLE_NOT_ALLOWED");
    }

    @Test
    void closingACampaignDeclinesPendingApplications() throws Exception {
        String spring = springId();
        Res closed = expect(call("POST", "/campaigns/" + spring + "/close", null), 200, null);
        assertThat(closed.str("$.status")).isEqualTo("CLOSED");
        assertThat(list(closed, "$.applications[*].status")).isNotEmpty().allMatch("REJECTED"::equals);
        expect(call("POST", "/campaigns/" + spring + "/close", null), 409, "CAMPAIGN_CLOSED");
        asLeo();
        assertThat(list(call("GET", "/campaigns", null), "$.content[*].id")).doesNotContain(spring);
        assertThat(call("GET", "/campaigns/" + spring, null).str("$.myApplication.status")).isEqualTo("REJECTED"); // still visible to applicants
        assertThat(list(call("GET", "/notifications", null), "$.content[*].title")).contains("“Spring home refresh” has closed");
        expect(call("POST", "/campaigns/" + spring + "/applications", PITCH), 409, "CAMPAIGN_CLOSED"); // checked before duplicates, as in the mock
    }

    @Test
    void campaignsAreHiddenFromOtherBrandsAndApplicationsFromOtherPeople() throws Exception {
        String spring = springId();
        String app = call("GET", "/campaigns/" + spring, null).str("$.applications[0].id");
        login("copperleaf@brands.demo.test", DEMO_PASSWORD);
        expect(call("GET", "/campaigns/" + spring, null), 404, "CAMPAIGN_NOT_FOUND");
        expect(call("POST", "/applications/" + app + "/reject", null), 404, "APPLICATION_NOT_FOUND");
        login("kabirfits@creators.demo.test", DEMO_PASSWORD);
        // An open campaign is visible to creators, but only the owner sees the applications.
        Res asCreator = call("GET", "/campaigns/" + spring, null);
        assertThat(list(asCreator, "$.applications")).isEmpty();
        assertThat(list(asCreator, "$.invites")).isEmpty();
    }

    @Test
    void theBrandDeclinesAnApplication() throws Exception {
        String spring = springId();
        String app = list(call("GET", "/campaigns/" + spring, null), "$.applications[?(@.creator.username == 'leomakes')].id").getFirst().toString();
        Res r = expect(call("POST", "/applications/" + app + "/reject", "{\"reason\":\"Going with a home-only creator.\"}"), 200, null);
        assertThat(r.str("$.status")).isEqualTo("REJECTED");
        expect(call("POST", "/applications/" + app + "/reject", null), 409, "APPLICATION_DECIDED");
        asLeo();
        assertThat(list(call("GET", "/notifications", null), "$.content[*].type")).contains("APPLICATION_REJECTED");
        expect(call("POST", "/applications/" + app + "/withdraw", null), 409, "APPLICATION_DECIDED");
    }

    @Test
    void invitesACreatorOnceShowsItToThemAndMarksItAppliedWhenTheyApply() throws Exception {
        String spring = springId();
        Res inv = expect(call("POST", "/campaigns/" + spring + "/invites", "{\"username\":\"LenaPets\",\"message\":\"Love your reels!\"}"), 201, null);
        assertThat(inv.str("$.status")).isEqualTo("INVITED");
        assertThat(inv.str("$.message")).isEqualTo("Love your reels!");
        expect(call("POST", "/campaigns/" + spring + "/invites", "{\"username\":\"lenapets\"}"), 409, "ALREADY_INVITED");
        expect(call("POST", "/campaigns/" + spring + "/invites", "{\"username\":\"leomakes\"}"), 409, "ALREADY_APPLIED");
        expect(call("POST", "/campaigns/" + spring + "/invites", "{\"username\":\"tarasings\"}"), 404, "CREATOR_NOT_FOUND");
        assertThat(list(call("GET", "/campaigns/" + spring, null), "$.invites[*].creator.username")).contains("lenapets");

        login("lenapets@creators.demo.test", DEMO_PASSWORD);
        assertThat(list(call("GET", "/notifications", null), "$.content[*].type")).contains("CAMPAIGN_INVITE");
        assertThat(list(call("GET", "/campaigns?invited=true", null), "$.content[*].id")).contains(spring);
        assertThat(call("GET", "/campaigns/" + spring, null).str("$.myInvite.status")).isEqualTo("INVITED");
        expect(call("POST", "/campaigns/" + spring + "/applications",
                "{\"pitch\":\"I make calm, well-lit product reels that convert for home brands.\",\"priceCents\":500000,\"deliveryDays\":5}"), 201, null);
        assertThat(call("GET", "/campaigns/" + spring, null).str("$.myInvite.status")).isEqualTo("APPLIED");
        expect(call("POST", "/invites/" + inv.str("$.id") + "/decline", null), 409, "ALREADY_APPLIED");
    }

    @Test
    void anInvitedCreatorMayDeclineAndInvitesNeedAnOpenCampaign() throws Exception {
        asBrand();
        String c = call("POST", "/campaigns", campaign("")).str("$.id");
        String inv = expect(call("POST", "/campaigns/" + c + "/invites", "{\"username\":\"kabirfits\"}"), 201, null).str("$.id");
        expect(call("POST", "/campaigns/" + c + "/close", null), 200, null); // a campaign with invites but no applications
        expect(call("POST", "/campaigns/" + c + "/invites", "{\"username\":\"lenapets\"}"), 409, "CAMPAIGN_CLOSED");
        login("kabirfits@creators.demo.test", DEMO_PASSWORD);
        assertThat(expect(call("POST", "/invites/" + inv + "/decline", null), 200, null).str("$.status")).isEqualTo("DECLINED");
        asLeo();
        expect(call("POST", "/invites/" + inv + "/decline", null), 404, "NOT_FOUND");
        expect(call("POST", "/campaigns/" + c + "/invites", "{\"username\":\"kabirfits\"}"), 403, "ROLE_NOT_ALLOWED");
    }

    @Test
    void letsTheCreatorRateTheBrandOnceAfterCompletionAndTheRatingShowsOnCampaigns() throws Exception {
        asLeo();
        String completed = call("GET", "/orders?status=COMPLETED", null).str("$.content[0].id");
        String open = call("GET", "/orders?status=IN_PROGRESS", null).str("$.content[0].id");
        expect(call("POST", "/orders/" + open + "/brand-review", "{\"rating\":5}"), 409, "INVALID_TRANSITION");
        Res r = expect(call("POST", "/orders/" + completed + "/brand-review", "{\"rating\":4,\"comment\":\"Clear brief and fast feedback.\"}"), 201, null);
        assertThat(num(r.get("$.rating"))).isEqualTo(4);
        expect(call("POST", "/orders/" + completed + "/brand-review", "{\"rating\":5}"), 409, "ALREADY_REVIEWED");
        Res o = call("GET", "/orders/" + completed, null);
        assertThat(o.str("$.brandReview.comment")).isEqualTo("Clear brief and fast feedback.");
        assertThat(num(o.get("$.brandRating.ratingCount"))).isEqualTo(1);
        assertThat(((Number) o.get("$.brandRating.ratingAvg")).doubleValue()).isEqualTo(4.0);
        assertThat(list(call("GET", "/campaigns?applied=true", null), "$.content[?(@.brand.name == 'Saltbay Supply Co.')].brandRating.ratingCount")).contains(1);
        asBrand();
        expect(call("POST", "/orders/" + completed + "/brand-review", "{\"rating\":1}"), 403, "ROLE_NOT_ALLOWED");
        assertThat(list(call("GET", "/notifications", null), "$.content[*].title")).contains("Leo Fernandes rated working with you");
    }
}
