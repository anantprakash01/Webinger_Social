package com.webinger.collab.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.webinger.collab.ledger.service.LedgerLines.Account;
import com.webinger.collab.ledger.service.LedgerService;
import com.webinger.collab.support.ApiTest;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Brand plans and subscriptions (FR-66, v3.2), ported from frontend/src/api/mock/handlers/plans.test.ts. */
class PlanApiTest extends ApiTest {
    static final AtomicInteger KEYS = new AtomicInteger();

    @Autowired
    LedgerService ledger;

    static String key() {
        return "plan-key-" + KEYS.incrementAndGet();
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

    /** Pays `amount` in the simulated Checkout for a SUBSCRIPTION session and returns the proof JSON. */
    String pay(long amount) throws Exception {
        String session = expect(call("POST", "/payments/sessions", "{\"purpose\":\"SUBSCRIPTION\",\"amountCents\":" + amount + "}"), 201, null).str("$.id");
        Res paid = call("POST", "/dev/razorpay/pay", "{\"sessionId\":\"" + session + "\",\"method\":\"UPI\",\"vpa\":\"success@razorpay\"}");
        return "{\"sessionId\":\"" + session + "\",\"razorpayPaymentId\":\"" + paid.str("$.razorpayPaymentId") + "\",\"razorpaySignature\":\"" + paid.str("$.razorpaySignature")
                + "\"}";
    }

    Res subscribe(String plan, String cycle, String payment) throws Exception {
        return call("POST", "/brands/me/subscription", "{\"plan\":\"" + plan + "\",\"cycle\":\"" + cycle + "\"" + (payment == null ? "" : ",\"payment\":" + payment) + "}", key());
    }

    long leoQuoteFeeBps() throws Exception {
        String pkg = call("GET", "/creators/leomakes", null).str("$.packages[0].id");
        return num(call("GET", "/orders/quote?packageId=" + pkg, null).get("$.brandFeeBps"));
    }

    /** Moves time on in the ways the mock test does (Simulate time is at most 720 hours per call). */
    void simulate(int hours) throws Exception {
        expect(call("POST", "/dev/simulate-time", "{\"hours\":" + hours + "}"), 200, null);
    }

    @Test
    void listsPlansPubliclyWithPricesFeesAndLimits() throws Exception {
        Res f = expect(call("GET", "/fees", null), 200, null);
        assertThat(list(f, "$.plans[*].plan")).containsExactly("FREE", "PRO", "PREMIUM");
        assertThat(list(f, "$.plans[*].brandFeeBps")).containsExactly(1000, 500, 200);
        assertThat(list(f, "$.plans[*].inquiryLimit")).containsExactly(5, 50, null);
        assertThat(num(f.get("$.plans[1].monthlyCents"))).isEqualTo(499_900);
        assertThat(num(f.get("$.plans[1].yearlyCents"))).isEqualTo(4_999_000);
        assertThat(num(f.get("$.plans[1].gstBps"))).isEqualTo(1800);
    }

    @Test
    void upgradingIsPaidNowWithGstLowersTheFeeOnNewOrdersAndIsPostedToTheLedger() throws Exception {
        asBrand();
        Res free = expect(call("GET", "/brands/me/subscription", null), 200, null);
        assertThat(free.str("$.status")).isEqualTo("FREE");
        assertThat(free.get("$.cycle")).isNull();
        assertThat(free.get("$.renewalCents")).isNull();
        assertThat(num(free.get("$.inquiries.limit"))).isEqualTo(5);
        assertThat(leoQuoteFeeBps()).isEqualTo(1000);

        // The payment must match price + 18% GST.
        expect(subscribe("PRO", "MONTHLY", pay(499_900)), 409, "AMOUNT_MISMATCH");
        expect(subscribe("PRO", "MONTHLY", null), 422, "VALIDATION_FAILED");
        expect(subscribe("FREE", "MONTHLY", null), 422, "USE_CANCEL");
        expect(subscribe("GOLD", "WEEKLY", null), 422, "VALIDATION_FAILED");

        Res s = expect(subscribe("PRO", "MONTHLY", pay(589_882)), 200, null);
        assertThat(s.str("$.plan")).isEqualTo("PRO");
        assertThat(s.str("$.cycle")).isEqualTo("MONTHLY");
        assertThat(s.str("$.status")).isEqualTo("ACTIVE");
        assertThat(num(s.get("$.brandFeeBps"))).isEqualTo(500);
        assertThat(num(s.get("$.renewalCents"))).isEqualTo(589_882);
        assertThat(s.str("$.methodLabel")).isNotBlank();
        assertThat(s.str("$.invoices[0].kind")).isEqualTo("NEW");
        assertThat(num(s.get("$.invoices[0].priceCents"))).isEqualTo(499_900);
        assertThat(num(s.get("$.invoices[0].gstCents"))).isEqualTo(89_982);
        assertThat(num(s.get("$.invoices[0].totalCents"))).isEqualTo(589_882);
        assertThat((Boolean) s.get("$.invoices[0].intraState")).isTrue();
        assertThat(s.str("$.invoices[0].number")).matches("WC/\\d{4}-\\d{2}/S\\d{4}");
        assertThat(num(s.get("$.inquiries.limit"))).isEqualTo(50);
        assertThat(leoQuoteFeeBps()).isEqualTo(500);

        String ref = "sub_" + s.str("$.invoices[0].id");
        assertThat(ledger.balance(ref, Account.PLATFORM_REVENUE)).isEqualTo(499_900);
        assertThat(ledger.balance(ref, Account.GST_PAYABLE)).isEqualTo(89_982);
        assertThat(ledger.unbalancedTransactions()).isEmpty();
        expect(subscribe("PRO", "MONTHLY", null), 409, "ALREADY_ON_PLAN");

        Res inbox = call("GET", "/notifications", null);
        assertThat(list(inbox, "$.content[?(@.type == 'PLAN_CHANGED')].title")).contains("You're on Pro");
        signOutLocally();
        expect(login("admin@demo.test", DEMO_PASSWORD), 200, null);
        Res audit = call("GET", "/admin/audit-logs?action=MONEY_MOVEMENT", null);
        assertThat(audit.str("$.content[0].entityType")).isEqualTo("SUBSCRIPTION");
        assertThat(audit.str("$.content[0].entityId")).isEqualTo(ref);
    }

    @Test
    void aPaymentCannotBeUsedTwiceAndARetryWithTheSameKeyIsNotChargedAgain() throws Exception {
        asBrand();
        String proof = pay(589_882);
        String k = key();
        String body = "{\"plan\":\"PRO\",\"cycle\":\"MONTHLY\",\"payment\":" + proof + "}";
        expect(call("POST", "/brands/me/subscription", body, k), 200, null);
        Res again = expect(call("POST", "/brands/me/subscription", body, k), 200, null);
        assertThat(list(again, "$.invoices")).hasSize(1);
        // Upgrading to Premium with the Pro payment's proof is refused.
        expect(call("POST", "/brands/me/subscription", "{\"plan\":\"PREMIUM\",\"cycle\":\"MONTHLY\",\"payment\":" + proof + "}", key()), 409, "SESSION_USED");
    }

    @Test
    void schedulesDowngradesAndCancellationsForThePeriodEndAndRenewsAutomatically() throws Exception {
        asBrand();
        expect(subscribe("PREMIUM", "MONTHLY", pay(1_769_882)), 200, null);
        // A lower plan: no payment, takes effect at renewal.
        Res down = expect(subscribe("PRO", "MONTHLY", null), 200, null);
        assertThat(down.str("$.plan")).isEqualTo("PREMIUM");
        assertThat(down.str("$.nextPlan")).isEqualTo("PRO");
        assertThat(num(down.get("$.renewalCents"))).isEqualTo(589_882);
        simulate(720);
        simulate(48);
        asBrand(); // the 7-day sign-in expired on the way
        Res renewed = call("GET", "/brands/me/subscription", null);
        assertThat(renewed.str("$.plan")).isEqualTo("PRO");
        assertThat(renewed.get("$.nextPlan")).isNull();
        assertThat(renewed.str("$.status")).isEqualTo("ACTIVE");
        assertThat(renewed.str("$.invoices[0].kind")).isEqualTo("RENEWAL");
        assertThat(renewed.str("$.invoices[0].plan")).isEqualTo("PRO");
        assertThat(ledger.unbalancedTransactions()).isEmpty();

        Res cancelling = expect(call("POST", "/brands/me/subscription/cancel", null), 200, null);
        assertThat(cancelling.str("$.status")).isEqualTo("CANCELLING");
        assertThat(cancelling.get("$.renewalCents")).isNull();
        expect(call("POST", "/brands/me/subscription/cancel", null), 409, "ALREADY_CANCELLING");
        assertThat(expect(call("POST", "/brands/me/subscription/resume", null), 200, null).str("$.status")).isEqualTo("ACTIVE");
        expect(call("POST", "/brands/me/subscription/resume", null), 409, "NOTHING_TO_RESUME");
        expect(call("POST", "/brands/me/subscription/cancel", null), 200, null);
        simulate(720);
        simulate(48);
        asBrand();
        Res back = call("GET", "/brands/me/subscription", null);
        assertThat(back.str("$.plan")).isEqualTo("FREE");
        assertThat(back.str("$.status")).isEqualTo("FREE");
        assertThat(num(back.get("$.brandFeeBps"))).isEqualTo(1000);
        assertThat(list(call("GET", "/notifications", null), "$.content[?(@.type == 'PLAN_CHANGED')].title")).contains("You are back on the Free plan");
        expect(call("POST", "/brands/me/subscription/cancel", null), 409, "NO_SUBSCRIPTION");
    }

    @Test
    void switchingYearlyToMonthlyWaitsForThePeriodEnd() throws Exception {
        asBrand();
        expect(subscribe("PRO", "YEARLY", pay(5_898_820)), 200, null);
        Res s = expect(subscribe("PRO", "MONTHLY", null), 200, null);
        assertThat(s.str("$.cycle")).isEqualTo("YEARLY");
        assertThat(s.str("$.nextCycle")).isEqualTo("MONTHLY");
        // Going back to what is active clears the scheduled change.
        Res undone = expect(subscribe("PRO", "YEARLY", null), 200, null);
        assertThat(undone.get("$.nextCycle")).isNull();
        // An upgrade during the period is paid now and starts a new period.
        Res up = expect(subscribe("PREMIUM", "YEARLY", pay(17_698_820)), 200, null);
        assertThat(up.str("$.invoices[0].kind")).isEqualTo("UPGRADE");
        assertThat(num(up.get("$.brandFeeBps"))).isEqualTo(200);
    }

    @Test
    void isBrandOnlyAndAdminsEditFeesPerPlan() throws Exception {
        expect(login("creator@demo.test", DEMO_PASSWORD), 200, null);
        expect(call("GET", "/brands/me/subscription", null), 403, "ROLE_NOT_ALLOWED");
        expect(call("POST", "/brands/me/subscription/cancel", null), 403, "ROLE_NOT_ALLOWED");
        expect(login("admin@demo.test", DEMO_PASSWORD), 200, null);
        Res fees = expect(call("PUT", "/admin/fees", "{\"plan\":\"PRO\",\"brandFeeBps\":400,\"creatorFeeBps\":1500}"), 200, null);
        assertThat(list(fees, "$.plans[?(@.plan == 'PRO')].brandFeeBps")).containsExactly(400);
        assertThat(num(fees.get("$.current.brandFeeBps"))).isEqualTo(1000);
        assertThat(list(call("GET", "/fees", null), "$.plans[?(@.plan == 'PRO')].brandFeeBps")).containsExactly(400);
    }

    @Test
    void anUnverifiedBrandCannotSubscribe() throws Exception {
        expect(login("unverified@demo.test", DEMO_PASSWORD), 200, null);
        expect(subscribe("PRO", "MONTHLY", null), 403, "EMAIL_NOT_VERIFIED");
    }

    @Test
    void theDemoBrandsOnPaidPlansHaveTheirInvoicesAndRenewOnTime() throws Exception {
        expect(login("copperleaf@brands.demo.test", DEMO_PASSWORD), 200, null);
        Res s = expect(call("GET", "/brands/me/subscription", null), 200, null);
        assertThat(s.str("$.plan")).isEqualTo("PRO");
        assertThat(s.str("$.methodLabel")).isEqualTo("UPI · nisha@okaxis");
        assertThat(list(s, "$.invoices[*].kind")).containsExactly("RENEWAL", "NEW");
        clock.advance(Duration.ofDays(8));
        expect(call("POST", "/dev/simulate-time", "{\"hours\":1}"), 200, null);
        expect(login("copperleaf@brands.demo.test", DEMO_PASSWORD), 200, null);
        assertThat(list(call("GET", "/brands/me/subscription", null), "$.invoices")).hasSize(3);
        expect(login("tidewell@brands.demo.test", DEMO_PASSWORD), 200, null);
        assertThat(call("GET", "/brands/me/subscription", null).str("$.plan")).isEqualTo("PREMIUM");
    }
}
