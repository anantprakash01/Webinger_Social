package com.webinger.collab.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.webinger.collab.ledger.service.LedgerLines.Account;
import com.webinger.collab.ledger.service.LedgerService;
import com.webinger.collab.support.ApiTest;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Admin tools (FR-80 – FR-85): summary, users (suspend, ban, reactivate), read-only impersonation, fees, the audit
 * log, reports and admin cancel. Ported from frontend/src/api/mock/handlers/admin.test.ts (the vetting cases live in
 * AdminVettingApiTest; the dispute and payout cases in their own modules).
 */
class AdminApiTest extends ApiTest {
    static final AtomicInteger KEYS = new AtomicInteger();

    @Autowired
    LedgerService ledger;

    static String key() {
        return "admin-key-" + KEYS.incrementAndGet();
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

    void asAdmin() throws Exception {
        expect(login("admin@demo.test", DEMO_PASSWORD), 200, null);
    }

    void asBrand() throws Exception {
        expect(login("brand@demo.test", DEMO_PASSWORD), 200, null);
    }

    void asLeo() throws Exception {
        expect(login("creator@demo.test", DEMO_PASSWORD), 200, null);
    }

    static final String BRIEF = "{\"requirements\":\"A short Reel with the tote bag, natural light.\",\"needsShipping\":false,\"links\":[],\"referenceFiles\":[]}";

    String leoPackage() throws Exception {
        return call("GET", "/creators/leomakes", null).str("$.packages[0].id");
    }

    /** Saltbay pays for a new order of Leo's first package; returns the create response. Signed in as the brand after. */
    Res newOrder() throws Exception {
        asBrand();
        String pkg = leoPackage();
        long total = num(call("GET", "/orders/quote?packageId=" + pkg, null).get("$.totalCents"));
        String session = call("POST", "/payments/sessions", "{\"purpose\":\"ORDER\",\"amountCents\":" + total + "}").str("$.id");
        Res paid = call("POST", "/dev/razorpay/pay", "{\"sessionId\":\"" + session + "\",\"method\":\"UPI\",\"vpa\":\"success@razorpay\"}");
        String proof = "{\"sessionId\":\"" + session + "\",\"razorpayPaymentId\":\"" + paid.str("$.razorpayPaymentId") + "\",\"razorpaySignature\":\""
                + paid.str("$.razorpaySignature") + "\"}";
        return expect(call("POST", "/orders", "{\"packageId\":\"" + pkg + "\",\"brief\":" + BRIEF + ",\"payment\":" + proof + "}", key()), 201, null);
    }

    String userId(String q) throws Exception {
        return call("GET", "/admin/users?q=" + q, null).str("$.content[0].id");
    }

    // ---------- access ----------

    @Test
    void summarisesTheQueuesAndRefusesNonAdmins() throws Exception {
        asAdmin();
        long pending = list(call("GET", "/admin/vetting", null), "$.content").size();
        Res s = expect(call("GET", "/admin/summary", null), 200, null);
        assertThat(num(s.get("$.pendingVetting"))).isEqualTo(pending);
        assertThat(num(s.get("$.openDisputes"))).isEqualTo(1);
        assertThat(num(s.get("$.openReports"))).isEqualTo(2);
        asBrand();
        expect(call("GET", "/admin/summary", null), 403, "ROLE_NOT_ALLOWED");
        expect(call("GET", "/admin/users", null), 403, "ROLE_NOT_ALLOWED");
        expect(call("GET", "/admin/fees", null), 403, "ROLE_NOT_ALLOWED");
        expect(call("GET", "/admin/audit-logs", null), 403, "ROLE_NOT_ALLOWED");
        expect(call("GET", "/admin/reports", null), 403, "ROLE_NOT_ALLOWED");
        signOutLocally();
        expect(call("GET", "/admin/summary", null), 401, null);
    }

    // ---------- users (FR-82) ----------

    @Test
    void listsAndFiltersUsersNewestFirst() throws Exception {
        asAdmin();
        Res all = expect(call("GET", "/admin/users", null), 200, null);
        assertThat(num(all.get("$.totalElements"))).isGreaterThan(10);
        Res creators = call("GET", "/admin/users?role=CREATOR&size=100", null);
        assertThat(list(creators, "$.content[*].role")).allMatch("CREATOR"::equals);
        Res brand = call("GET", "/admin/users?q=brand@demo.test", null);
        assertThat(brand.str("$.content[0].label")).isEqualTo("Saltbay Supply Co.");
        assertThat(num(brand.get("$.content[0].orderCount"))).isGreaterThan(0);
        assertThat(num(call("GET", "/admin/users?q=nobody-matches-this", null).get("$.totalElements"))).isZero();
    }

    @Test
    void suspendingACreatorEndsTheirSessionsAndHidesThemReactivatingRestores() throws Exception {
        asLeo();
        String leoRefresh = refreshCookie;
        asAdmin();
        String adminRefresh = refreshCookie;
        Res leo = call("GET", "/admin/users?q=leo fernandes", null);
        assertThat(leo.str("$.content[0].role")).isEqualTo("CREATOR");
        assertThat(leo.str("$.content[0].status")).isEqualTo("ACTIVE");
        assertThat(leo.str("$.content[0].label")).isEqualTo("leomakes");
        String id = leo.str("$.content[0].id");

        Res shortReason = expect(call("PATCH", "/admin/users/" + id, "{\"status\":\"SUSPENDED\",\"reason\":\"short\"}"), 422, "VALIDATION_FAILED");
        assertThat(list(shortReason, "$.errors[*].field")).contains("reason");
        expect(call("PATCH", "/admin/users/" + id, "{\"status\":\"FROZEN\",\"reason\":\"Investigating a fraud report.\"}"), 422, "VALIDATION_FAILED");
        Res done = expect(call("PATCH", "/admin/users/" + id, "{\"status\":\"SUSPENDED\",\"reason\":\"Investigating a fraud report.\"}"), 200, null);
        assertThat(done.str("$.status")).isEqualTo("SUSPENDED");
        assertThat(call("GET", "/admin/audit-logs?action=USER_STATUS_CHANGED", null).str("$.content[0].entityId")).isEqualTo(id);

        // Leo's refresh token no longer works.
        refreshCookie = leoRefresh;
        accessToken = null;
        assertThat(call("POST", "/auth/refresh", null).status()).isEqualTo(401);
        refreshCookie = adminRefresh;
        asAdmin();

        assertThat(num(call("GET", "/creators?q=leomakes", null).get("$.totalElements"))).isZero();
        signOutLocally();
        expect(call("GET", "/creators/leomakes", null), 404, null);
        expect(login("creator@demo.test", DEMO_PASSWORD), 403, "ACCOUNT_SUSPENDED");

        asAdmin();
        expect(call("PATCH", "/admin/users/" + id, "{\"status\":\"ACTIVE\",\"reason\":\"Report checked, all fine.\"}"), 200, null);
        assertThat(num(call("GET", "/creators?q=leomakes", null).get("$.totalElements"))).isEqualTo(1);
        asLeo();

        asAdmin();
        String me = userId("admin@demo.test");
        expect(call("PATCH", "/admin/users/" + me, "{\"status\":\"BANNED\",\"reason\":\"Trying to ban myself.\"}"), 403, "SELF_CHANGE");
        expect(call("PATCH", "/admin/users/01JD0000000000000000NOBODY", "{\"status\":\"BANNED\",\"reason\":\"Nobody to ban here.\"}"), 404, "USER_NOT_FOUND");
    }

    @Test
    void aBannedBrandCannotSignIn() throws Exception {
        asAdmin();
        String id = userId("brand@demo.test");
        expect(call("PATCH", "/admin/users/" + id, "{\"status\":\"BANNED\",\"reason\":\"Repeated off-platform payment requests.\"}"), 200, null);
        Res r = login("brand@demo.test", DEMO_PASSWORD);
        assertThat(r.status()).isEqualTo(403);
    }

    @Test
    void impersonationIsReadOnlyAuditedAndReturnsToTheAdmin() throws Exception {
        asAdmin();
        String adminToken = accessToken;
        String brand = userId("brand@demo.test");
        Res viewed = expect(call("POST", "/admin/users/" + brand + "/impersonate", null), 200, null);
        assertThat(viewed.str("$.user.email")).isEqualTo("brand@demo.test");
        assertThat(viewed.str("$.user.impersonatedBy")).isEqualTo("Sam Mehta");
        assertThat(viewed.cookie()).isNull(); // the admin's refresh cookie stays

        assertThat(call("GET", "/me", null).str("$.impersonatedBy")).isEqualTo("Sam Mehta");
        assertThat(num(call("GET", "/orders", null).get("$.totalElements"))).isGreaterThan(0);
        String pkg = leoPackage();
        expect(call("POST", "/orders", "{\"packageId\":\"" + pkg + "\",\"brief\":" + BRIEF + "}", key()), 403, "READ_ONLY_IMPERSONATION");
        expect(call("PATCH", "/me", "{\"name\":\"Someone else\"}"), 403, "READ_ONLY_IMPERSONATION");

        // Stopping is client-side: the admin's own token comes back.
        accessToken = adminToken;
        assertThat(call("GET", "/me", null).str("$.email")).isEqualTo("admin@demo.test");
        assertThat(call("GET", "/me", null).get("$.impersonatedBy")).isNull();
        assertThat(call("GET", "/admin/audit-logs?action=IMPERSONATION_STARTED", null).str("$.content[0].entityId")).isEqualTo(brand);

        expect(call("POST", "/admin/users/" + userId("admin@demo.test") + "/impersonate", null), 403, "ROLE_NOT_ALLOWED");
    }

    // ---------- fees (FR-83) ----------

    @Test
    void newOrdersUseTheNewFeesExistingOrdersKeepTheirs() throws Exception {
        asBrand();
        String existing = call("GET", "/orders", null).str("$.content[0].id");
        long existingFee = num(call("GET", "/orders/" + existing, null).get("$.money.brandFeeCents"));

        asAdmin();
        Res settings = expect(call("GET", "/admin/fees", null), 200, null);
        assertThat(num(settings.get("$.current.brandFeeBps"))).isEqualTo(1000);
        assertThat(list(settings, "$.history")).hasSize(3);

        Res tooHigh = expect(call("PUT", "/admin/fees", "{\"brandFeeBps\":5000,\"creatorFeeBps\":1500}"), 422, "VALIDATION_FAILED");
        assertThat(list(tooHigh, "$.errors[*].field")).contains("brandFeeBps");
        expect(call("PUT", "/admin/fees", "{\"brandFeeBps\":-1,\"creatorFeeBps\":1500}"), 422, "VALIDATION_FAILED");
        expect(call("PUT", "/admin/fees", "{\"brandFeeBps\":800.5,\"creatorFeeBps\":1500}"), 422, null);

        Res s = expect(call("PUT", "/admin/fees", "{\"brandFeeBps\":800,\"creatorFeeBps\":1200}"), 200, null);
        assertThat(num(s.get("$.current.brandFeeBps"))).isEqualTo(800);
        assertThat(num(s.get("$.current.creatorFeeBps"))).isEqualTo(1200);
        assertThat(s.str("$.current.changedBy")).isEqualTo("Sam Mehta");
        assertThat(list(s, "$.history")).hasSize(4); // seeded FREE, PRO, PREMIUM + this change
        Res audit = call("GET", "/admin/audit-logs?action=FEES_CHANGED", null);
        assertThat(audit.str("$.content[0].summary")).isEqualTo("Free plan fees: brand 10% → 8%, creator 15% → 12%");
        assertThat(num(audit.get("$.content[0].before.brandFeeBps"))).isEqualTo(1000);

        Res current = call("GET", "/fees", null);
        assertThat(num(current.get("$.brandFeeBps"))).isEqualTo(800);
        assertThat(num(current.get("$.creatorFeeBps"))).isEqualTo(1200);

        String orderId = newOrder().str("$.orderId");
        long price = num(call("GET", "/orders/" + orderId, null).get("$.money.priceCents"));
        assertThat(num(call("GET", "/orders/" + orderId, null).get("$.money.brandFeeCents"))).isEqualTo((price * 800 + 5000) / 10000);
        assertThat(num(call("GET", "/orders/" + existing, null).get("$.money.brandFeeCents"))).isEqualTo(existingFee);
    }

    // ---------- audit log (FR-84) ----------

    @Test
    void recordsEveryMoneyMovementIncludingNewOnes() throws Exception {
        asAdmin();
        Res first = expect(call("GET", "/admin/audit-logs?action=MONEY_MOVEMENT", null), 200, null);
        long before = num(first.get("$.totalElements"));
        assertThat(before).isGreaterThan(0);
        assertThat(first.get("$.content[0].after")).isInstanceOf(java.util.Map.class); // JSON, not a string

        String orderId = newOrder().str("$.orderId");
        asAdmin();
        long afterCreate = num(call("GET", "/admin/audit-logs?action=MONEY_MOVEMENT", null).get("$.totalElements"));
        asLeo();
        expect(call("POST", "/orders/" + orderId + "/accept", null, key()), 200, null);
        asAdmin();
        Res after = call("GET", "/admin/audit-logs?action=MONEY_MOVEMENT", null);
        assertThat(num(after.get("$.totalElements"))).isEqualTo(afterCreate + 1);
        assertThat(after.str("$.content[0].entityId")).isEqualTo(orderId);
        assertThat(after.str("$.content[0].actorName")).isEqualTo("Leo Fernandes");

        Res paged = call("GET", "/admin/audit-logs?size=5&page=1", null);
        assertThat(list(paged, "$.content")).hasSize(5);
        assertThat(num(paged.get("$.page"))).isEqualTo(1);
    }

    // ---------- reports (FR-85) ----------

    @Test
    void anyoneCanReportAdminsResolve() throws Exception {
        asBrand();
        expect(call("POST", "/reports", "{\"targetType\":\"CREATOR\",\"targetId\":\"nobody-at-all\",\"reason\":\"SPAM\"}"), 404, "TARGET_NOT_FOUND");
        expect(call("POST", "/reports", "{\"targetType\":\"PLANET\",\"targetId\":\"leomakes\",\"reason\":\"SPAM\"}"), 422, "VALIDATION_FAILED");
        Res r = expect(call("POST", "/reports", "{\"targetType\":\"CREATOR\",\"targetId\":\"leomakes\",\"reason\":\"SCAM\",\"details\":\"Asked for a deposit by email.\"}"), 201,
                null);
        assertThat(r.str("$.status")).isEqualTo("OPEN");
        assertThat(r.str("$.targetLabel")).isEqualTo("Creator Leo Fernandes (@leomakes)");
        assertThat(r.str("$.targetLink")).isEqualTo("/u/leomakes");
        expect(call("POST", "/reports", "{\"targetType\":\"CREATOR\",\"targetId\":\"leomakes\",\"reason\":\"SCAM\"}"), 409, "ALREADY_REPORTED");

        asAdmin();
        Res open = expect(call("GET", "/admin/reports?status=OPEN", null), 200, null);
        assertThat(list(open, "$.content[*].id")).contains(r.str("$.id"));
        assertThat(list(open, "$.content[*].status")).allMatch("OPEN"::equals);
        assertThat(list(call("GET", "/admin/reports", null), "$.content")).hasSizeGreaterThan(list(open, "$.content").size());
        // The seeded report on Leo's masked chat message links to the conversation.
        assertThat(list(open, "$.content[?(@.targetType == 'MESSAGE')].targetLink").getFirst().toString()).startsWith("/messages/");

        String id = r.str("$.id");
        expect(call("POST", "/admin/reports/" + id + "/resolve", "{\"status\":\"DISMISSED\",\"note\":\"No\"}"), 422, "VALIDATION_FAILED");
        Res done = expect(call("POST", "/admin/reports/" + id + "/resolve", "{\"status\":\"DISMISSED\",\"note\":\"No evidence found.\"}"), 200, null);
        assertThat(done.str("$.status")).isEqualTo("DISMISSED");
        assertThat(done.str("$.resolutionNote")).isEqualTo("No evidence found.");
        expect(call("POST", "/admin/reports/" + id + "/resolve", "{\"status\":\"DISMISSED\",\"note\":\"Again please.\"}"), 409, "REPORT_CLOSED");
        expect(call("POST", "/admin/reports/NOPE/resolve", "{\"status\":\"DISMISSED\",\"note\":\"Again please.\"}"), 404, "REPORT_NOT_FOUND");
        assertThat(call("GET", "/admin/audit-logs?action=REPORT_RESOLVED", null).str("$.content[0].entityId")).isEqualTo(id);
    }

    // ---------- admin cancel ----------

    @Test
    void anAdminCancelsAnAcceptedOrderAndRefundsTheBrandOnce() throws Exception {
        String orderId = newOrder().str("$.orderId");
        asLeo();
        expect(call("POST", "/orders/" + orderId + "/accept", null, key()), 200, null);
        asAdmin();
        expect(call("POST", "/admin/orders/" + orderId + "/cancel", "{\"reason\":\"short\"}", key()), 422, "VALIDATION_FAILED");
        String k = key();
        Res c = expect(call("POST", "/admin/orders/" + orderId + "/cancel", "{\"reason\":\"The creator asked us to cancel; brand agreed.\"}", k), 200, null);
        assertThat(c.str("$.orderId")).isEqualTo(orderId);
        assertThat(c.str("$.status")).isEqualTo("REFUNDED");
        assertThat(num(c.get("$.refundedCents"))).isGreaterThan(0);
        Res again = expect(call("POST", "/admin/orders/" + orderId + "/cancel", "{\"reason\":\"The creator asked us to cancel; brand agreed.\"}", k), 200, null);
        assertThat(num(again.get("$.refundedCents"))).isEqualTo(num(c.get("$.refundedCents")));
        assertThat(ledger.balance(orderId, Account.ESCROW)).isZero();
        assertThat(ledger.unbalancedTransactions()).isEmpty();
        assertThat(call("GET", "/admin/audit-logs?action=ORDER_CANCELLED", null).str("$.content[0].entityId")).isEqualTo(orderId);
        asBrand();
        expect(call("POST", "/admin/orders/" + orderId + "/cancel", "{\"reason\":\"Brands cannot do this one.\"}", key()), 403, "ROLE_NOT_ALLOWED");
    }
}
