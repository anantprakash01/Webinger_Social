package com.webinger.collab.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.webinger.collab.ledger.service.LedgerLines.Account;
import com.webinger.collab.ledger.service.LedgerService;
import com.webinger.collab.support.ApiTest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The dispute workflow (v3.1, FR-81, FR-64): ported from frontend/src/api/mock/handlers/disputes.test.ts and the
 * dispute cases in admin.test.ts — the creator's response, evidence from both sides, the admin's decision (release,
 * full or partial refund) and the refund-reason report.
 */
class DisputeApiTest extends ApiTest {
    static final AtomicInteger KEYS = new AtomicInteger();

    @Autowired
    LedgerService ledger;

    static String key() {
        return "dispute-key-" + KEYS.incrementAndGet();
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

    /** A fresh Saltbay → Leo order, delivered and disputed by the brand (signed in as the brand after). Returns the order. */
    Res disputedOrder() throws Exception {
        asBrand();
        String pkg = call("GET", "/creators/leomakes", null).str("$.packages[0].id");
        long total = num(call("GET", "/orders/quote?packageId=" + pkg, null).get("$.totalCents"));
        String session = call("POST", "/payments/sessions", "{\"purpose\":\"ORDER\",\"amountCents\":" + total + "}").str("$.id");
        Res paid = call("POST", "/dev/razorpay/pay", "{\"sessionId\":\"" + session + "\",\"method\":\"UPI\",\"vpa\":\"success@razorpay\"}");
        String proof = "{\"sessionId\":\"" + session + "\",\"razorpayPaymentId\":\"" + paid.str("$.razorpayPaymentId") + "\",\"razorpaySignature\":\""
                + paid.str("$.razorpaySignature") + "\"}";
        String id = expect(call("POST", "/orders", "{\"packageId\":\"" + pkg + "\",\"brief\":" + BRIEF + ",\"payment\":" + proof + "}", key()), 201, null).str("$.orderId");
        asLeo();
        expect(call("POST", "/orders/" + id + "/accept", null, key()), 200, null);
        expect(call("POST", "/orders/" + id + "/deliver", "{\"items\":[{\"type\":\"POST_URL\",\"url\":\"https://www.instagram.com/p/demo123/\"}],\"note\":null}", key()), 200, null);
        asBrand();
        return expect(call("POST", "/orders/" + id + "/dispute", "{\"note\":\"The product is not visible in the first ten seconds.\",\"reasonCode\":\"NOT_AS_BRIEFED\"}",
                key()), 200, null);
    }

    /** The admin's view of the open dispute on this order. */
    @SuppressWarnings("unchecked")
    Map<String, Object> adminDispute(String orderId) throws Exception {
        asAdmin();
        Res open = expect(call("GET", "/admin/disputes?status=OPEN", null), 200, null);
        return (Map<String, Object>) list(open, "$.content[?(@.orderId == '" + orderId + "')]").getFirst();
    }

    static String resolve(String resolution, String reason, Long refund, String note) {
        return "{\"resolution\":\"" + resolution + "\",\"resolutionReason\":" + (reason == null ? "null" : "\"" + reason + "\"")
                + (refund == null ? "" : ",\"refundCents\":" + refund) + ",\"note\":\"" + note + "\"}";
    }

    // ---------- Both sides (v3.1) ----------

    @Test
    void recordsTheReasonGivesTheCreator48HoursToRespondOnceAndNotifiesTheBrand() throws Exception {
        Res o = disputedOrder();
        String id = o.str("$.id");
        assertThat(o.str("$.dispute.status")).isEqualTo("OPEN");
        assertThat(o.str("$.dispute.reasonCode")).isEqualTo("NOT_AS_BRIEFED");
        assertThat(o.get("$.dispute.creatorResponse")).isNull();
        assertThat(list(o, "$.dispute.evidence")).isEmpty();
        assertThat(Duration.between(Instant.parse(o.str("$.dispute.openedAt")), Instant.parse(o.str("$.dispute.respondBy")))).isEqualTo(Duration.ofHours(48));
        assertThat(list(o, "$.allowedActions")).contains("ADD_EVIDENCE").doesNotContain("DISPUTE_RESPOND");
        expect(call("POST", "/orders/" + id + "/dispute/response", "{\"response\":\"Brands cannot answer their own dispute.\"}"), 403, "ROLE_NOT_ALLOWED");

        asLeo();
        assertThat(list(call("GET", "/orders/" + id, null), "$.allowedActions")).contains("DISPUTE_RESPOND", "ADD_EVIDENCE");
        Res tooShort = expect(call("POST", "/orders/" + id + "/dispute/response", "{\"response\":\"Too short\"}"), 422, "VALIDATION_FAILED");
        assertThat(list(tooShort, "$.errors[*].message")).contains("Explain your side in at least 20 characters.");
        Res after = expect(call("POST", "/orders/" + id + "/dispute/response", "{\"response\":\"The product appears at 0:02 as agreed in chat on Monday.\"}"), 200, null);
        assertThat(after.str("$.dispute.creatorResponse")).isEqualTo("The product appears at 0:02 as agreed in chat on Monday.");
        assertThat(after.str("$.dispute.respondedAt")).isNotNull();
        assertThat(list(after, "$.allowedActions")).doesNotContain("DISPUTE_RESPOND");
        expect(call("POST", "/orders/" + id + "/dispute/response", "{\"response\":\"Trying to answer a second time here.\"}"), 409, "ALREADY_RESPONDED");

        asBrand();
        Res inbox = call("GET", "/notifications", null);
        assertThat(list(inbox, "$.content[?(@.type == 'DISPUTE_UPDATE')].title")).contains("Leo Fernandes responded to your dispute");
    }

    @Test
    void closesTheResponseWindowAfter48Hours() throws Exception {
        String id = disputedOrder().str("$.id");
        clock.advance(Duration.ofHours(49));
        asLeo();
        assertThat(list(call("GET", "/orders/" + id, null), "$.allowedActions")).doesNotContain("DISPUTE_RESPOND");
        expect(call("POST", "/orders/" + id + "/dispute/response", "{\"response\":\"Late answer after the window closed.\"}"), 409, "RESPONSE_WINDOW_PASSED");
    }

    @Test
    void ordersWithoutADisputeAndOtherPeoplesOrdersAreRefused() throws Exception {
        asLeo();
        String inProgress = list(call("GET", "/orders?status=IN_PROGRESS", null), "$.content[*].id").getFirst().toString();
        expect(call("POST", "/orders/" + inProgress + "/dispute/response", "{\"response\":\"There is no dispute on this order at all.\"}"), 404, "DISPUTE_NOT_FOUND");
        expect(call("POST", "/orders/01JD0000000000000000NOBODY/dispute/evidence", "{\"kind\":\"LINK\",\"url\":\"https://example.com/x\"}"), 404, "ORDER_NOT_FOUND");
        asAdmin();
        expect(call("POST", "/orders/" + inProgress + "/dispute/evidence", "{\"kind\":\"LINK\",\"url\":\"https://example.com/x\"}"), 403, "ROLE_NOT_ALLOWED");
    }

    @Test
    void takesEvidenceFromBothSidesUpToFiveEachUntilResolved() throws Exception {
        String id = disputedOrder().str("$.id");
        Res insecure = expect(call("POST", "/orders/" + id + "/dispute/evidence", "{\"kind\":\"LINK\",\"url\":\"http://insecure.example.com\"}"), 422, "VALIDATION_FAILED");
        assertThat(list(insecure, "$.errors[*].field")).contains("url");
        expect(call("POST", "/orders/" + id + "/dispute/evidence", "{\"kind\":\"FILE\",\"url\":\"javascript:alert(1)\"}"), 422, "VALIDATION_FAILED");
        expect(call("POST", "/orders/" + id + "/dispute/evidence", "{\"kind\":\"VIDEO\",\"url\":\"https://example.com/v\"}"), 422, "VALIDATION_FAILED");
        for (int i = 0; i < 5; i++) {
            expect(call("POST", "/orders/" + id + "/dispute/evidence", "{\"kind\":\"LINK\",\"url\":\"https://example.com/proof-" + i + "\",\"note\":\"Proof " + i + "\"}"), 200, null);
        }
        Res full = call("GET", "/orders/" + id, null);
        assertThat(list(full, "$.allowedActions")).doesNotContain("ADD_EVIDENCE");
        expect(call("POST", "/orders/" + id + "/dispute/evidence", "{\"kind\":\"LINK\",\"url\":\"https://example.com/proof-6\"}"), 409, "EVIDENCE_LIMIT");

        asLeo();
        Res withFile = expect(call("POST", "/orders/" + id + "/dispute/evidence", "{\"kind\":\"FILE\",\"url\":\"/demo/work-01.svg\",\"name\":\"Timestamped frame\"}"), 200, null);
        assertThat(list(withFile, "$.dispute.evidence[*].by")).containsExactly("BRAND", "BRAND", "BRAND", "BRAND", "BRAND", "CREATOR");
        assertThat(withFile.str("$.dispute.evidence[5].name")).isEqualTo("Timestamped frame");
        assertThat(withFile.str("$.dispute.evidence[0].note")).isEqualTo("Proof 0");

        Map<String, Object> d = adminDispute(id);
        assertThat((List<?>) d.get("evidence")).hasSize(6);
        String did = d.get("id").toString();
        Res noReason = expect(call("POST", "/admin/disputes/" + did + "/resolve", "{\"resolution\":\"RELEASE\",\"note\":\"Product is visible early enough.\"}", key()), 422,
                "VALIDATION_FAILED");
        assertThat(list(noReason, "$.errors[*].field")).contains("resolutionReason");
        expect(call("POST", "/admin/disputes/" + did + "/resolve", resolve("RELEASE", "WORK_MATCHES_BRIEF", null, "Product is visible early enough."), key()), 200, null);

        asLeo();
        expect(call("POST", "/orders/" + id + "/dispute/evidence", "{\"kind\":\"LINK\",\"url\":\"https://example.com/late\"}"), 409, "DISPUTE_RESOLVED");
        Res done = call("GET", "/orders/" + id, null);
        assertThat(done.str("$.dispute.status")).isEqualTo("RESOLVED");
        assertThat(done.str("$.dispute.resolutionReason")).isEqualTo("WORK_MATCHES_BRIEF");
        assertThat(done.str("$.dispute.resolutionNote")).isEqualTo("Product is visible early enough.");
        assertThat(list(done, "$.allowedActions")).doesNotContain("ADD_EVIDENCE", "DISPUTE_RESPOND");
    }

    // ---------- Admin (FR-81, FR-64) ----------

    @Test
    void theSeededDisputeIsListedWithItsEvidenceAndNonAdminsAreRefused() throws Exception {
        asAdmin();
        Res open = expect(call("GET", "/admin/disputes?status=OPEN", null), 200, null);
        assertThat(list(open, "$.content")).hasSize(1);
        assertThat(open.str("$.content[0].reasonCode")).isEqualTo("NOT_AS_BRIEFED");
        assertThat(open.str("$.content[0].brand.name")).isEqualTo("Saltbay Supply Co.");
        assertThat(open.str("$.content[0].creator.username")).isEqualTo("leomakes");
        assertThat(open.str("$.content[0].brandPlan")).isEqualTo("FREE");
        assertThat(list(open, "$.content[0].evidence[*].by")).containsExactly("BRAND");
        assertThat(num(open.get("$.content[0].money.totalCents"))).isGreaterThan(0);
        assertThat(open.str("$.content[0].id")).hasSize(26);

        Res all = call("GET", "/admin/disputes", null);
        assertThat(list(all, "$.content[*].status")).containsExactly("OPEN", "RESOLVED");
        assertThat(all.str("$.content[1].resolutionReason")).isEqualTo("QUALITY_BELOW_STANDARD");
        assertThat(all.str("$.content[1].creatorResponse")).startsWith("Two clips");

        asBrand();
        expect(call("GET", "/admin/disputes", null), 403, "ROLE_NOT_ALLOWED");
        expect(call("GET", "/admin/disputes/report", null), 403, "ROLE_NOT_ALLOWED");
        expect(call("POST", "/admin/disputes/" + open.str("$.content[0].id") + "/resolve", resolve("RELEASE", "OTHER", null, "Brands cannot decide."), key()), 403,
                "ROLE_NOT_ALLOWED");
    }

    @Test
    void releasesThePaymentToTheCreator() throws Exception {
        String id = disputedOrder().str("$.id");
        Map<String, Object> d = adminDispute(id);
        String did = d.get("id").toString();
        String k = key();
        Res res = expect(call("POST", "/admin/disputes/" + did + "/resolve", resolve("RELEASE", "WORK_MATCHES_BRIEF", null, "The delivery matches the brief."), k), 200, null);
        assertThat(res.str("$.status")).isEqualTo("RESOLVED");
        assertThat(res.str("$.resolution")).isEqualTo("RELEASE");
        assertThat(num(res.get("$.refundCents"))).isZero();
        assertThat(res.str("$.resolvedAt")).isNotNull();
        // A retry with the same key answers the same decision instead of failing.
        assertThat(expect(call("POST", "/admin/disputes/" + did + "/resolve", resolve("RELEASE", "WORK_MATCHES_BRIEF", null, "The delivery matches the brief."), k), 200, null)
                .str("$.status")).isEqualTo("RESOLVED");

        assertThat(call("GET", "/orders/" + id, null).str("$.status")).isEqualTo("COMPLETED");
        assertThat(ledger.balance(id, Account.ESCROW)).isZero();
        expect(call("POST", "/admin/disputes/" + did + "/resolve", resolve("RELEASE", "WORK_MATCHES_BRIEF", null, "Trying to resolve twice."), key()), 409, "DISPUTE_RESOLVED");
        Res audit = call("GET", "/admin/audit-logs?action=DISPUTE_RESOLVED", null);
        assertThat(audit.str("$.content[0].entityId")).isEqualTo(id);
        assertThat(audit.str("$.content[0].summary")).isEqualTo("Dispute resolved: release");
        expect(call("POST", "/admin/disputes/01JD0000000000000000NOBODY/resolve", resolve("RELEASE", "OTHER", null, "Nothing to resolve here."), key()), 404,
                "DISPUTE_NOT_FOUND");

        asLeo();
        Res inbox = call("GET", "/notifications", null);
        assertThat(list(inbox, "$.content[*].link")).contains("/creator/orders/" + id);
    }

    @Test
    void refundsInPartCappedAtTheCreatorPayoutOrInFull() throws Exception {
        String id = disputedOrder().str("$.id");
        Map<String, Object> d = adminDispute(id);
        String did = d.get("id").toString();
        @SuppressWarnings("unchecked")
        Map<String, Object> money = (Map<String, Object>) d.get("money");
        long payout = num(money.get("creatorPayoutCents"));
        long total = num(money.get("totalCents"));
        expect(call("POST", "/admin/disputes/" + did + "/resolve", resolve("PARTIAL_REFUND", "QUALITY_BELOW_STANDARD", payout + 1, "Too much refund attempted."), key()), 422,
                "INVALID_REFUND_AMOUNT");
        Res missing = expect(call("POST", "/admin/disputes/" + did + "/resolve", resolve("PARTIAL_REFUND", "QUALITY_BELOW_STANDARD", null, "Missing the refund amount."), key()),
                422, "VALIDATION_FAILED");
        assertThat(list(missing, "$.errors[*].message")).contains("Enter the refund amount.");
        expect(call("POST", "/admin/disputes/" + did + "/resolve", resolve("FULL_REFUND", "BRIEF_NOT_FOLLOWED", null, "short"), key()), 422, "VALIDATION_FAILED");

        Res res = expect(call("POST", "/admin/disputes/" + did + "/resolve", resolve("FULL_REFUND", "BRIEF_NOT_FOLLOWED", null, "Wrong product shown throughout."), key()), 200,
                null);
        assertThat(res.str("$.resolution")).isEqualTo("FULL_REFUND");
        assertThat(num(res.get("$.refundCents"))).isEqualTo(total);
        Res o = call("GET", "/orders/" + id, null);
        assertThat(o.str("$.status")).isEqualTo("REFUNDED");
        assertThat(o.str("$.payment.status")).isEqualTo("REFUNDED");
        assertThat(num(o.get("$.payment.refundedCents"))).isEqualTo(total);
        assertThat(ledger.unbalancedTransactions()).isEmpty();
    }

    @Test
    void aPartialRefundComesOutOfTheCreatorsShare() throws Exception {
        String id = disputedOrder().str("$.id");
        Map<String, Object> d = adminDispute(id);
        Res res = expect(call("POST", "/admin/disputes/" + d.get("id") + "/resolve", resolve("PARTIAL_REFUND", "QUALITY_BELOW_STANDARD", 50_000L, "One clip unusable."), key()),
                200, null);
        assertThat(res.str("$.resolution")).isEqualTo("PARTIAL_REFUND");
        assertThat(num(res.get("$.refundCents"))).isEqualTo(50_000);
        Res o = call("GET", "/orders/" + id, null);
        assertThat(o.str("$.status")).isEqualTo("REFUNDED");
        assertThat(num(o.get("$.payment.refundedCents"))).isEqualTo(50_000);
        assertThat(ledger.balance(id, Account.ESCROW)).isZero();
        assertThat(ledger.unbalancedTransactions()).isEmpty();
        assertThat(call("GET", "/admin/audit-logs?action=DISPUTE_RESOLVED", null).str("$.content[0].summary"))
                .isEqualTo("Dispute resolved: partial refund, ₹500.00 refunded");
    }

    @Test
    void reportsRefundsByReasonForAdminsOnly() throws Exception {
        String id = disputedOrder().str("$.id");
        Map<String, Object> d = adminDispute(id);
        @SuppressWarnings("unchecked")
        long total = num(((Map<String, Object>) d.get("money")).get("totalCents"));
        expect(call("POST", "/admin/disputes/" + d.get("id") + "/resolve", resolve("FULL_REFUND", "BRIEF_NOT_FOLLOWED", null, "Brief clearly required the product first."),
                key()), 200, null);
        Res r = expect(call("GET", "/admin/disputes/report?days=30", null), 200, null);
        assertThat(num(r.get("$.days"))).isEqualTo(30);
        assertThat(num(r.get("$.fullRefunds"))).isGreaterThanOrEqualTo(1);
        assertThat(num(r.get("$.open"))).isEqualTo(1); // the seeded one
        assertThat(list(r, "$.byReason[?(@.reason == 'BRIEF_NOT_FOLLOWED')].count")).containsExactly(1);
        assertThat(num(list(r, "$.byReason[?(@.reason == 'BRIEF_NOT_FOLLOWED')].refundedCents").getFirst())).isEqualTo(total);
        assertThat(num(list(r, "$.byBrandReason[?(@.reasonCode == 'NOT_AS_BRIEFED')].count").getFirst())).isGreaterThanOrEqualTo(1);
        assertThat(r.get("$.avgHoursToResolve")).isNotNull();

        Res defaults = call("GET", "/admin/disputes/report?days=nonsense", null);
        assertThat(num(defaults.get("$.days"))).isEqualTo(90);
        assertThat(num(call("GET", "/admin/disputes/report?days=9999", null).get("$.days"))).isEqualTo(365);
        assertThat(num(call("GET", "/admin/summary", null).get("$.openDisputes"))).isEqualTo(1);
    }
}
