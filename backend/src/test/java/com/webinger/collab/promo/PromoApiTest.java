package com.webinger.collab.promo;

import static org.assertj.core.api.Assertions.assertThat;

import com.webinger.collab.ledger.service.LedgerLines.Account;
import com.webinger.collab.ledger.service.LedgerService;
import com.webinger.collab.support.ApiTest;
import com.webinger.collab.user.domain.User;
import com.webinger.collab.user.repository.UserRepository;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Promo codes and referral credits (v3.3), ported from frontend/src/api/mock/handlers/promos.test.ts. */
class PromoApiTest extends ApiTest {
    static final AtomicInteger KEYS = new AtomicInteger();

    @Autowired
    LedgerService ledger;

    @Autowired
    UserRepository userRepo;

    static String key() {
        return "promo-key-" + KEYS.incrementAndGet();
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
        expect(login("brand@demo.test", DEMO_PASSWORD), 200, null);
    }

    void asLeo() throws Exception {
        expect(login("creator@demo.test", DEMO_PASSWORD), 200, null);
    }

    void asAdmin() throws Exception {
        expect(login("admin@demo.test", DEMO_PASSWORD), 200, null);
    }

    static final String BRIEF = "{\"requirements\":\"A short Reel with the tote bag, natural light.\",\"needsShipping\":false,\"links\":[],\"referenceFiles\":[]}";

    /** Leo's cheapest package of at least ₹5,000 (DIWALI10's minimum): [id, priceCents]. */
    @SuppressWarnings("unchecked")
    Object[] pkg(String username) throws Exception {
        List<Map<String, Object>> pkgs = list(call("GET", "/creators/" + username, null), "$.packages");
        Map<String, Object> p = pkgs.stream().filter(k -> num(k.get("priceCents")) >= 5_000_00).min(Comparator.comparingLong(k -> num(k.get("priceCents")))).orElseThrow();
        return new Object[] { p.get("id").toString(), num(p.get("priceCents")) };
    }

    String pay(long amount) throws Exception {
        String session = call("POST", "/payments/sessions", "{\"purpose\":\"ORDER\",\"amountCents\":" + amount + "}").str("$.id");
        Res paid = call("POST", "/dev/razorpay/pay", "{\"sessionId\":\"" + session + "\",\"method\":\"UPI\",\"vpa\":\"success@razorpay\"}");
        return "{\"sessionId\":\"" + session + "\",\"razorpayPaymentId\":\"" + paid.str("$.razorpayPaymentId") + "\",\"razorpaySignature\":\"" + paid.str("$.razorpaySignature")
                + "\"}";
    }

    record Bought(Res quote, String orderId) {}

    /** Places an order the way checkout does: quote → pay amountDue → create. */
    Bought buy(String username, String promoCode, boolean useCredits) throws Exception {
        String id = pkg(username)[0].toString();
        Res q = expect(call("GET", "/orders/quote?packageId=" + id + (promoCode == null ? "" : "&promoCode=" + promoCode) + (useCredits ? "&useCredits=true" : ""), null), 200,
                null);
        String body = "{\"packageId\":\"" + id + "\",\"brief\":" + BRIEF + ",\"payment\":" + pay(num(q.get("$.amountDueCents"))) + ",\"promoCode\":"
                + (promoCode == null ? "null" : "\"" + promoCode + "\"") + ",\"useCredits\":" + useCredits + "}";
        Res created = expect(call("POST", "/orders", body, key()), 201, null);
        assertThat(num(created.get("$.totalCents"))).isEqualTo(num(q.get("$.totalCents")));
        assertThat(num(created.get("$.paidCents"))).isEqualTo(num(q.get("$.amountDueCents")));
        return new Bought(q, created.str("$.orderId"));
    }

    long creditBalance() throws Exception {
        return num(call("GET", "/me/referrals", null).get("$.creditBalanceCents"));
    }

    // ---------- Promo codes ----------

    @Test
    void quotesTheDiscountChargesTheRestAndFundsTheGapFromPromotionsAtCapture() throws Exception {
        asBrand();
        long price = (long) pkg("leomakes")[1];
        Bought b = buy("leomakes", "diwali10", false);
        long expected = Math.min((price * 1000 + 5000) / 10000, 2_000_00);
        assertThat(b.quote().str("$.discount.promoCode")).isEqualTo("DIWALI10");
        assertThat(num(b.quote().get("$.discount.promoCents"))).isEqualTo(expected);
        assertThat(num(b.quote().get("$.discount.creditCents"))).isZero();
        assertThat(num(b.quote().get("$.amountDueCents"))).isEqualTo(num(b.quote().get("$.totalCents")) - expected);
        assertThat(b.quote().str("$.promoDescription")).isEqualTo("10% off (up to ₹2,000)");

        asLeo();
        Res o = expect(call("POST", "/orders/" + b.orderId() + "/accept", null, key()), 200, null);
        assertThat(num(o.get("$.money.paidCents"))).isEqualTo(num(b.quote().get("$.amountDueCents")));
        assertThat(num(o.get("$.money.discount.promoCents"))).isEqualTo(expected);
        assertThat(o.str("$.money.discount.promoCode")).isEqualTo("DIWALI10");
        assertThat(num(o.get("$.payment.amountCents"))).isEqualTo(num(b.quote().get("$.amountDueCents")));
        assertThat(ledger.balance(b.orderId(), Account.ESCROW)).isEqualTo(num(b.quote().get("$.totalCents")));
        assertThat(ledger.balance(b.orderId(), Account.PROMOTIONS)).isEqualTo(-expected);
        assertThat(ledger.unbalancedTransactions()).isEmpty();
    }

    @Test
    void rejectsBadExpiredFirstOrderOnlyAndReusedCodesWithAFieldError() throws Exception {
        asBrand();
        String id = pkg("leomakes")[0].toString();
        Res nope = expect(call("GET", "/orders/quote?packageId=" + id + "&promoCode=NOPE", null), 422, "PROMO_NOT_FOUND");
        assertThat(list(nope, "$.errors[*].field")).containsExactly("promoCode");
        expect(call("GET", "/orders/quote?packageId=" + id + "&promoCode=MONSOON15", null), 422, "PROMO_EXPIRED");
        expect(call("GET", "/orders/quote?packageId=" + id + "&promoCode=WELCOME500", null), 422, "PROMO_FIRST_ORDER"); // Saltbay has orders
        buy("leomakes", "DIWALI10", false);
        expect(call("GET", "/orders/quote?packageId=" + id + "&promoCode=DIWALI10", null), 422, "PROMO_ALREADY_USED");
        // Paying the undiscounted total with a code that cannot be used creates nothing.
        long total = num(call("GET", "/orders/quote?packageId=" + id, null).get("$.totalCents"));
        expect(call("POST", "/orders", "{\"packageId\":\"" + id + "\",\"brief\":" + BRIEF + ",\"payment\":" + pay(total) + ",\"promoCode\":\"DIWALI10\"}", key()), 422,
                "PROMO_ALREADY_USED");
    }

    @Test
    void aCodeBelowItsMinimumIsRefused() throws Exception {
        asBrand();
        // A ₹1,000 custom offer is below DIWALI10's ₹5,000 minimum.
        Res r = expect(call("GET", "/orders/quote?creatorUsername=leomakes&priceCents=100000&promoCode=DIWALI10", null), 422, "PROMO_MIN_ORDER");
        assertThat(r.str("$.detail")).isEqualTo("This code needs an order of at least ₹5,000.00.");
    }

    @Test
    void givesTheCodeAndCreditBackWhenTheOrderClosesOrIsFullyRefunded() throws Exception {
        asBrand();
        assertThat(creditBalance()).isEqualTo(1_000_00); // the seeded reward for inviting Copperleaf
        Bought first = buy("leomakes", "DIWALI10", true);
        assertThat(creditBalance()).isZero(); // all ₹1,000 used
        expect(call("POST", "/orders/" + first.orderId() + "/cancel", null, key()), 200, null);
        assertThat(creditBalance()).isEqualTo(1_000_00);
        Bought again = buy("leomakes", "DIWALI10", true); // the code is free again
        assertThat(num(again.quote().get("$.discount.creditCents"))).isEqualTo(1_000_00);

        asLeo();
        expect(call("POST", "/orders/" + again.orderId() + "/accept", null, key()), 200, null);
        asAdmin();
        expect(call("POST", "/admin/orders/" + again.orderId() + "/cancel", "{\"reason\":\"Creator cannot deliver due to illness.\"}", key()), 200, null);
        Res o = call("GET", "/orders/" + again.orderId(), null);
        assertThat(num(o.get("$.payment.refundedCents"))).isEqualTo(num(again.quote().get("$.amountDueCents")));
        assertThat(ledger.balance(again.orderId(), Account.ESCROW)).isZero();
        assertThat(ledger.balance(again.orderId(), Account.PROMOTIONS)).isZero();
        assertThat(ledger.unbalancedTransactions()).isEmpty();
        asBrand();
        assertThat(creditBalance()).isEqualTo(1_000_00);
        Res mine = call("GET", "/me/referrals", null);
        assertThat(list(mine, "$.credits[*].reason")).contains("ORDER_USED", "ORDER_RETURNED", "REFERRAL_REWARD");
    }

    @Test
    void adminsCreatePauseAndTrackCodes() throws Exception {
        asAdmin();
        expect(call("POST", "/admin/promo-codes", "{\"code\":\"x\",\"description\":\"Too short\",\"kind\":\"FLAT\",\"flatCents\":50000}"), 422, "VALIDATION_FAILED");
        Res noAmount = expect(call("POST", "/admin/promo-codes", "{\"code\":\"NOAMOUNT\",\"description\":\"No amount\",\"kind\":\"PERCENT\"}"), 422, "VALIDATION_FAILED");
        assertThat(list(noAmount, "$.errors[*].message")).contains("Enter the discount.");
        Res p = expect(call("POST", "/admin/promo-codes", "{\"code\":\"launch300\",\"description\":\"Launch week\",\"kind\":\"FLAT\",\"flatCents\":30000,\"firstOrderOnly\":false}"),
                201, null);
        assertThat(p.str("$.code")).isEqualTo("LAUNCH300");
        assertThat(p.str("$.status")).isEqualTo("ACTIVE");
        assertThat(num(p.get("$.redemptions"))).isZero();
        String id = p.str("$.id");
        expect(call("POST", "/admin/promo-codes", "{\"code\":\"LAUNCH300\",\"description\":\"Again\",\"kind\":\"FLAT\",\"flatCents\":30000}"), 409, "PROMO_CODE_TAKEN");
        assertThat(expect(call("PATCH", "/admin/promo-codes/" + id, "{\"active\":false}"), 200, null).str("$.status")).isEqualTo("PAUSED");
        expect(call("PATCH", "/admin/promo-codes/" + id, "{\"active\":\"no\"}"), 422, "VALIDATION_FAILED");
        expect(call("PATCH", "/admin/promo-codes/promo_nothing", "{\"active\":true}"), 404, "NOT_FOUND");

        asBrand();
        expect(call("GET", "/orders/quote?packageId=" + pkg("leomakes")[0] + "&promoCode=LAUNCH300", null), 422, "PROMO_INACTIVE");
        expect(call("GET", "/admin/promo-codes", null), 403, "ROLE_NOT_ALLOWED");
        asAdmin();
        expect(call("PATCH", "/admin/promo-codes/" + id, "{\"active\":true}"), 200, null);
        asBrand();
        buy("leomakes", "LAUNCH300", false);
        asAdmin();
        Res all = call("GET", "/admin/promo-codes", null);
        assertThat(list(all, "$.content[?(@.id == '" + id + "')].redemptions")).containsExactly(1);
        assertThat(list(all, "$.content[?(@.id == '" + id + "')].discountGivenCents")).containsExactly(30000);
        assertThat(list(all, "$.content[*].code")).contains("WELCOME500", "DIWALI10", "MONSOON15");
        assertThat(list(all, "$.content[?(@.code == 'MONSOON15')].status")).containsExactly("EXPIRED");
        assertThat(num(call("GET", "/admin/audit-logs?action=PROMO_CHANGED", null).get("$.totalElements"))).isEqualTo(3);
    }

    // ---------- Referrals ----------

    @Test
    void aBrandInvitedWithACodeGetsWelcomeCreditAndTheInviterEarnsCreditOnTheirFirstCompletedOrder() throws Exception {
        Res invite = expect(call("GET", "/referrals/maya7k2q", null), 200, null);
        assertThat(invite.str("$.referrerName")).isEqualTo("Saltbay Supply Co.");
        assertThat(invite.str("$.role")).isEqualTo("BRAND");
        assertThat(num(invite.get("$.welcomeCreditCents"))).isEqualTo(500_00);
        expect(call("GET", "/referrals/NOSUCHCODE", null), 404, "REFERRAL_NOT_FOUND");

        Res wrong = expect(call("POST", "/auth/register",
                "{\"role\":\"CREATOR\",\"name\":\"Wrong Role\",\"email\":\"wrong@x.test\",\"password\":\"abc12345\",\"acceptTerms\":true,\"referralCode\":\"MAYA7K2Q\"}"), 422,
                "REFERRAL_ROLE_MISMATCH");
        assertThat(list(wrong, "$.errors[*].field")).containsExactly("referralCode");
        assertThat(userRepo.existsByEmail("wrong@x.test")).isFalse();
        expect(call("POST", "/auth/register",
                "{\"role\":\"BRAND\",\"name\":\"Nobody\",\"email\":\"nobody@x.test\",\"password\":\"abc12345\",\"acceptTerms\":true,\"referralCode\":\"NOSUCHCODE\"}"), 422,
                "REFERRAL_NOT_FOUND");

        expect(call("POST", "/auth/register",
                "{\"role\":\"BRAND\",\"name\":\"Rhea Kapoor\",\"email\":\"rhea@brand.test\",\"password\":\"abc12345\",\"acceptTerms\":true,\"referralCode\":\"maya7k2q\"}"), 201,
                null);
        User rhea = userRepo.findByEmail("rhea@brand.test").orElseThrow();
        rhea.setEmailVerifiedAt(appClock.instant());
        userRepo.saveAndFlush(rhea);
        Res mine = expect(call("GET", "/me/referrals", null), 200, null);
        assertThat(mine.str("$.role")).isEqualTo("BRAND");
        assertThat(num(mine.get("$.creditBalanceCents"))).isEqualTo(500_00);
        assertThat(num(mine.get("$.refereeRewardCents"))).isEqualTo(500_00);
        assertThat(mine.str("$.code")).matches("^RHEA[A-Z2-9]{4}$");
        assertThat(mine.str("$.shareUrl")).isEqualTo("/signup?role=brand&ref=" + mine.str("$.code"));
        assertThat(call("GET", "/me/referrals", null).str("$.code")).isEqualTo(mine.str("$.code")); // stable

        // Rhea's first order with the welcome credit, accepted, delivered, approved.
        Bought b = buy("leomakes", null, true);
        assertThat(num(b.quote().get("$.discount.creditCents"))).isEqualTo(500_00);
        asLeo();
        expect(call("POST", "/orders/" + b.orderId() + "/accept", null, key()), 200, null);
        expect(call("POST", "/orders/" + b.orderId() + "/deliver", "{\"items\":[{\"type\":\"POST_URL\",\"url\":\"https://www.instagram.com/p/rhea1/\"}],\"note\":null}", key()), 200,
                null);
        expect(login("rhea@brand.test", "abc12345"), 200, null);
        expect(call("POST", "/orders/" + b.orderId() + "/approve", null, key()), 200, null);
        assertThat(ledger.unbalancedTransactions()).isEmpty();

        asBrand();
        Res maya = call("GET", "/me/referrals", null);
        assertThat(num(maya.get("$.creditBalanceCents"))).isEqualTo(2_000_00); // seeded ₹1,000 + ₹1,000 for Rhea
        assertThat(list(maya, "$.referred[?(@.name == 'Rhea Kapoor')].status")).containsExactly("REWARDED");
        assertThat(list(maya, "$.referred[?(@.name == 'Rhea Kapoor')].rewardCents")).containsExactly(1_000_00);
        assertThat(list(call("GET", "/notifications", null), "$.content[?(@.type == 'REFERRAL_REWARD')].title")).contains("You earned ₹1,000.00 credit");
    }

    @Test
    void aCreatorEarnsABalanceBonusWhenTheCreatorTheyInvitedCompletesAFirstOrder() throws Exception {
        asLeo();
        Res leo = expect(call("GET", "/me/referrals", null), 200, null);
        assertThat(leo.str("$.code")).isEqualTo("LEO4XR8M");
        assertThat(leo.str("$.role")).isEqualTo("CREATOR");
        assertThat(num(leo.get("$.creditBalanceCents"))).isZero();
        assertThat(num(leo.get("$.referrerRewardCents"))).isEqualTo(500_00);
        assertThat(list(leo, "$.referred[*].name")).containsExactly("Ivy Mathew");
        long before = num(call("GET", "/payouts/balance", null).get("$.availableCents"));

        // Make Leo the inviter of another approved creator.
        User other = userRepo.findByEmail("anayabeauty@creators.demo.test").orElseThrow();
        other.setReferredBy(userRepo.findByEmail("creator@demo.test").orElseThrow().getId());
        userRepo.saveAndFlush(other);
        asBrand();
        Bought b = buy("anayabeauty", null, false);
        expect(login("anayabeauty@creators.demo.test", DEMO_PASSWORD), 200, null);
        expect(call("POST", "/orders/" + b.orderId() + "/accept", null, key()), 200, null);
        expect(call("POST", "/orders/" + b.orderId() + "/deliver", "{\"items\":[{\"type\":\"POST_URL\",\"url\":\"https://www.instagram.com/p/ref1/\"}],\"note\":null}", key()), 200,
                null);
        asBrand();
        expect(call("POST", "/orders/" + b.orderId() + "/approve", null, key()), 200, null);
        asLeo();
        assertThat(num(call("GET", "/payouts/balance", null).get("$.availableCents"))).isEqualTo(before + 500_00);
        assertThat(num(call("GET", "/me/referrals", null).get("$.earnedCents"))).isEqualTo(500_00);
        assertThat(ledger.unbalancedTransactions()).isEmpty();
    }

    @Test
    void adminsHaveNoReferrals() throws Exception {
        asAdmin();
        expect(call("GET", "/me/referrals", null), 403, "ROLE_NOT_ALLOWED");
    }
}
