package com.webinger.collab.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.webinger.collab.ledger.service.LedgerService;
import com.webinger.collab.support.ApiTest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The collaboration around an order (launch-readiness phase C), ported from frontend/src/api/mock/handlers/collab.test.ts:
 * drafts before posting, product shipping, more time and post results. None of them change the status or move money.
 */
class CollaborationApiTest extends ApiTest {
    static final String BRIEF = "{\"requirements\":\"A short Reel with the tote bag, natural light.\",\"needsShipping\":false}";
    static final String SHIPPING_BRIEF = "{\"requirements\":\"A short Reel with the tote bag, natural light.\",\"needsShipping\":true,"
            + "\"shippingAddress\":{\"name\":\"Saltbay Supply Co.\",\"line1\":\"12 Residency Road\",\"city\":\"Bengaluru\",\"postalCode\":\"560025\",\"country\":\"IN\"}}";
    static final AtomicInteger KEYS = new AtomicInteger();

    @Autowired
    LedgerService ledger;

    static String key() {
        return "collab-key-" + KEYS.incrementAndGet();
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

    /** A fresh Saltbay → Leo order, accepted (IN_PROGRESS) unless told otherwise. Ends signed in as Leo if accepted, else as the brand. */
    String newOrder(String brief, boolean accept) throws Exception {
        asBrand();
        String pkg = call("GET", "/creators/leomakes", null).str("$.packages[0].id");
        long total = ((Number) call("GET", "/orders/quote?packageId=" + pkg, null).get("$.totalCents")).longValue();
        String session = call("POST", "/payments/sessions", "{\"purpose\":\"ORDER\",\"amountCents\":" + total + "}").str("$.id");
        Res paid = call("POST", "/dev/razorpay/pay", "{\"sessionId\":\"" + session + "\",\"method\":\"UPI\",\"vpa\":\"success@razorpay\"}");
        String proof = "{\"sessionId\":\"" + session + "\",\"razorpayPaymentId\":\"" + paid.str("$.razorpayPaymentId") + "\",\"razorpaySignature\":\"" + paid.str("$.razorpaySignature")
                + "\"}";
        String id = expect(call("POST", "/orders", "{\"packageId\":\"" + pkg + "\",\"brief\":" + brief + ",\"payment\":" + proof + "}", key()), 201, null).str("$.orderId");
        if (accept) {
            asLeo();
            expect(call("POST", "/orders/" + id + "/accept", null, key()), 200, null);
        }
        return id;
    }

    static final String DRAFT = "{\"items\":[{\"type\":\"POST_URL\",\"url\":\"https://example.com/draft/1\"}],\"note\":\"First cut\"}";

    @Test
    void theCreatorSharesDraftsAndTheBrandApprovesOrAsksForChangesWithoutMovingMoney() throws Exception {
        String id = newOrder(BRIEF, true);
        long escrow = ledger.balance(id, com.webinger.collab.ledger.service.LedgerLines.Account.ESCROW);
        Res o = expect(call("POST", "/orders/" + id + "/drafts", DRAFT), 201, null);
        assertThat(o.str("$.drafts[0].status")).isEqualTo("PENDING");
        assertThat(o.str("$.drafts[0].note")).isEqualTo("First cut");
        String draft = o.str("$.drafts[0].id");
        expect(call("POST", "/orders/" + id + "/drafts", DRAFT), 409, "DRAFT_PENDING");
        expect(call("POST", "/orders/" + id + "/drafts/" + draft + "/review", "{\"decision\":\"APPROVE\"}"), 403, "ROLE_NOT_ALLOWED");

        asBrand();
        expect(call("POST", "/orders/" + id + "/drafts/" + draft + "/review", "{\"decision\":\"CHANGES\",\"note\":\"short\"}"), 422, "VALIDATION_FAILED");
        o = expect(call("POST", "/orders/" + id + "/drafts/" + draft + "/review", "{\"decision\":\"CHANGES\",\"note\":\"Show the logo in the first 3 seconds.\"}"), 200, null);
        assertThat(o.str("$.drafts[0].status")).isEqualTo("CHANGES_REQUESTED");
        assertThat(o.str("$.drafts[0].feedback")).isEqualTo("Show the logo in the first 3 seconds.");
        expect(call("POST", "/orders/" + id + "/drafts/" + draft + "/review", "{\"decision\":\"APPROVE\"}"), 409, "DRAFT_REVIEWED");

        asLeo();
        String second = expect(call("POST", "/orders/" + id + "/drafts", "{\"items\":[{\"type\":\"POST_URL\",\"url\":\"https://example.com/draft/2\"}]}"), 201, null)
                .str("$.drafts[0].id");
        asBrand();
        o = expect(call("POST", "/orders/" + id + "/drafts/" + second + "/review", "{\"decision\":\"APPROVE\"}"), 200, null);
        assertThat(list(o, "$.drafts[*].status")).containsExactly("APPROVED", "CHANGES_REQUESTED");
        assertThat(o.str("$.status")).isEqualTo("IN_PROGRESS");
        assertThat(((Number) o.get("$.revisionCount")).intValue()).isZero();
        assertThat(list(o, "$.events[*].type")).contains("DRAFT_SHARED", "DRAFT_CHANGES_REQUESTED", "DRAFT_APPROVED");
        assertThat(ledger.balance(id, com.webinger.collab.ledger.service.LedgerLines.Account.ESCROW)).isEqualTo(escrow);

        asLeo();
        assertThat(list(call("GET", "/notifications", null), "$.content[*].title")).contains("Draft approved", "Changes requested on your draft");
        asBrand();
        assertThat(list(call("GET", "/notifications", null), "$.content[*].title")).contains("Leo shared a draft");
    }

    @Test
    void draftsOnlyWhileInProgress() throws Exception {
        String id = newOrder(BRIEF, false);
        asLeo();
        expect(call("POST", "/orders/" + id + "/drafts", DRAFT), 409, "INVALID_TRANSITION");
    }

    @Test
    void recordsTheCourierAndTrackingAndTheCreatorConfirmsReceipt() throws Exception {
        String plain = newOrder(BRIEF, true);
        asBrand();
        expect(call("PUT", "/orders/" + plain + "/shipment", "{\"courier\":\"Delhivery\",\"trackingNumber\":\"DL123456\"}"), 409, "NO_SHIPPING");

        String id = newOrder(SHIPPING_BRIEF, false);
        Res bad = expect(call("PUT", "/orders/" + id + "/shipment", "{\"courier\":\"D\",\"trackingNumber\":\"1\"}"), 422, "VALIDATION_FAILED");
        assertThat(list(bad, "$.errors[*].field")).containsExactlyInAnyOrder("courier", "trackingNumber");
        expect(call("PUT", "/orders/" + id + "/shipment", "{\"courier\":\"Delhivery\",\"trackingNumber\":\"DL 1234\"}"), 422, "VALIDATION_FAILED");
        Res o = expect(call("PUT", "/orders/" + id + "/shipment", "{\"courier\":\"Delhivery\",\"trackingNumber\":\"DL123456\"}"), 200, null);
        assertThat(o.str("$.shipment.courier")).isEqualTo("Delhivery");
        assertThat(o.str("$.shipment.trackingNumber")).isEqualTo("DL123456");
        assertThat((Object) o.get("$.shipment.receivedAt")).isNull();
        // The brand can correct the tracking number until the product arrives.
        assertThat(expect(call("PUT", "/orders/" + id + "/shipment", "{\"courier\":\"Delhivery\",\"trackingNumber\":\"DL654321\"}"), 200, null).str("$.shipment.trackingNumber"))
                .isEqualTo("DL654321");

        asLeo();
        assertThat(list(call("GET", "/notifications", null), "$.content[*].title")).contains("Product shipped to you");
        o = expect(call("POST", "/orders/" + id + "/shipment/received", null), 200, null);
        assertThat(o.str("$.shipment.receivedAt")).isNotNull();
        expect(call("POST", "/orders/" + id + "/shipment/received", null), 409, "ALREADY_RECEIVED");
        asBrand();
        expect(call("PUT", "/orders/" + id + "/shipment", "{\"courier\":\"Blue Dart\",\"trackingNumber\":\"BD99999\"}"), 409, "ALREADY_RECEIVED");
        expect(call("POST", "/orders/" + plain + "/shipment/received", null), 403, "ROLE_NOT_ALLOWED");
    }

    @Test
    void movesTheDueDateOnlyWhenTheBrandAccepts() throws Exception {
        String id = newOrder(BRIEF, true);
        Instant before = Instant.parse(call("GET", "/orders/" + id, null).str("$.dueAt"));
        Res tooLong = expect(call("POST", "/orders/" + id + "/extension", "{\"extraDays\":15,\"reason\":\"The product arrived late.\"}"), 422, null);
        assertThat(tooLong.str("$.errors[0].message")).isEqualTo("1 to 14 days.");
        Res o = expect(call("POST", "/orders/" + id + "/extension", "{\"extraDays\":3,\"reason\":\"The product arrived late.\"}"), 201, null);
        assertThat(o.str("$.extension.status")).isEqualTo("PENDING");
        assertThat(((Number) o.get("$.extension.extraDays")).intValue()).isEqualTo(3);
        expect(call("POST", "/orders/" + id + "/extension", "{\"extraDays\":2,\"reason\":\"Another reason here.\"}"), 409, "EXTENSION_PENDING");

        asBrand();
        assertThat(list(call("GET", "/notifications", null), "$.content[*].title")).contains("Leo asked for more time");
        o = expect(call("POST", "/orders/" + id + "/extension/review", "{\"decision\":\"DECLINE\"}"), 200, null);
        assertThat(Instant.parse(o.str("$.dueAt"))).isEqualTo(before);
        asLeo();
        call("POST", "/orders/" + id + "/extension", "{\"extraDays\":3,\"reason\":\"The product arrived late.\"}");
        asBrand();
        o = expect(call("POST", "/orders/" + id + "/extension/review", "{\"decision\":\"ACCEPT\"}"), 200, null);
        assertThat(Duration.between(before, Instant.parse(o.str("$.dueAt")))).isEqualTo(Duration.ofDays(3));
        assertThat(o.str("$.extension.status")).isEqualTo("ACCEPTED");
        expect(call("POST", "/orders/" + id + "/extension/review", "{\"decision\":\"ACCEPT\"}"), 409, "NO_PENDING_EXTENSION");
        assertThat(list(o, "$.events[*].type")).contains("EXTENSION_REQUESTED", "EXTENSION_DECLINED", "EXTENSION_ACCEPTED");
    }

    @Test
    void theCreatorRecordsPostResultsShownOnTheBrandDashboard() throws Exception {
        String id = newOrder(BRIEF, true);
        Res o = expect(call("POST", "/orders/" + id + "/deliver",
                "{\"items\":[{\"type\":\"FILE\",\"url\":\"/demo/work-01.svg\",\"name\":\"Raw\"},{\"type\":\"POST_URL\",\"url\":\"https://example.com/p/9\"}]}", key()), 200, null);
        String d = o.str("$.deliveries[0].id");
        expect(call("PUT", "/orders/" + id + "/deliveries/" + d + "/metrics", "{\"itemIndex\":0,\"views\":1,\"likes\":1,\"comments\":1}"), 422, "VALIDATION_FAILED");
        expect(call("PUT", "/orders/" + id + "/deliveries/" + d + "/metrics", "{\"itemIndex\":1,\"views\":-1,\"likes\":1,\"comments\":1}"), 422, "VALIDATION_FAILED");
        o = expect(call("PUT", "/orders/" + id + "/deliveries/" + d + "/metrics", "{\"itemIndex\":1,\"views\":54000,\"likes\":3100,\"comments\":120,\"reach\":40000}"), 200, null);
        assertThat(((Number) o.get("$.deliveries[0].items[1].metrics.views")).longValue()).isEqualTo(54_000);
        assertThat((Object) o.get("$.deliveries[0].items[1].metrics.shares")).isNull();
        assertThat(((Number) o.get("$.deliveries[0].items[1].metrics.reach")).longValue()).isEqualTo(40_000);
        assertThat((Object) o.get("$.deliveries[0].items[0].metrics")).isNull();
        // Updating the numbers adds no second timeline event.
        call("PUT", "/orders/" + id + "/deliveries/" + d + "/metrics", "{\"itemIndex\":1,\"views\":60000,\"likes\":3300,\"comments\":130}");
        assertThat(list(call("GET", "/orders/" + id, null), "$.events[?(@.type == 'METRICS_ADDED')]")).hasSize(1);

        asBrand();
        expect(call("PUT", "/orders/" + id + "/deliveries/" + d + "/metrics", "{\"itemIndex\":1,\"views\":1,\"likes\":1,\"comments\":1}"), 403, "ROLE_NOT_ALLOWED");
        Res stats = call("GET", "/brands/me/stats", null);
        assertThat(list(stats, "$.deliveredPosts[?(@.orderId == '" + id + "')].metrics.views")).containsExactly(60_000);
        assertThat(list(call("GET", "/notifications", null), "$.content[*].title")).contains("Post results added");
    }

    @Test
    void otherPeopleCannotTouchTheOrder() throws Exception {
        String id = newOrder(BRIEF, true);
        login("kabirfits@creators.demo.test", DEMO_PASSWORD);
        expect(call("POST", "/orders/" + id + "/drafts", DRAFT), 404, "ORDER_NOT_FOUND");
        expect(call("POST", "/orders/" + id + "/extension", "{\"extraDays\":3,\"reason\":\"The product arrived late.\"}"), 404, "ORDER_NOT_FOUND");
    }
}
