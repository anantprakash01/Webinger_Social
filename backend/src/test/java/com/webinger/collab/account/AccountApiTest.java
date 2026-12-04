package com.webinger.collab.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.webinger.collab.ledger.service.LedgerLines.Account;
import com.webinger.collab.ledger.service.LedgerService;
import com.webinger.collab.messaging.OutboxMessageRepository;
import com.webinger.collab.support.ApiTest;
import com.webinger.collab.user.domain.User;
import com.webinger.collab.user.repository.UserRepository;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Account settings (v2.2, FR-06) and admin cancel (FR-37), ported from frontend/src/api/mock/handlers/account.test.ts. */
class AccountApiTest extends ApiTest {
    static final AtomicInteger KEYS = new AtomicInteger();

    @Autowired
    LedgerService ledger;

    @Autowired
    UserRepository userRepo;

    @Autowired
    OutboxMessageRepository outbox;

    static String key() {
        return "account-key-" + KEYS.incrementAndGet();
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

    // ---------- FR-37: admin cancels an accepted order ----------

    @Test
    void anAdminCancelRefundsTheBrandInFullNotifiesBothSidesAndIsAudited() throws Exception {
        expect(login("brand@demo.test", DEMO_PASSWORD), 200, null);
        String id = list(call("GET", "/orders?status=IN_PROGRESS", null), "$.content[*].id").getFirst().toString();
        long total = num(call("GET", "/orders/" + id, null).get("$.money.totalCents"));
        expect(call("POST", "/admin/orders/" + id + "/cancel", "{\"reason\":\"Creator stopped responding.\"}", key()), 403, "ROLE_NOT_ALLOWED");
        expect(login("admin@demo.test", DEMO_PASSWORD), 200, null);
        assertThat(list(call("GET", "/orders/" + id, null), "$.allowedActions")).contains("ADMIN_CANCEL");
        expect(call("POST", "/admin/orders/" + id + "/cancel", "{\"reason\":\"short\"}", key()), 422, "VALIDATION_FAILED");
        Res r = expect(call("POST", "/admin/orders/" + id + "/cancel", "{\"reason\":\"Creator stopped responding for a week.\"}", key()), 200, null);
        assertThat(r.str("$.status")).isEqualTo("REFUNDED");
        assertThat(num(r.get("$.refundedCents"))).isEqualTo(total);
        assertThat(ledger.balance(id, Account.ESCROW)).isZero();
        assertThat(ledger.unbalancedTransactions()).isEmpty();
        assertThat(call("GET", "/admin/audit-logs?action=ORDER_CANCELLED", null).str("$.content[0].entityId")).isEqualTo(id);
        expect(call("POST", "/admin/orders/" + id + "/cancel", "{\"reason\":\"Trying to cancel twice.\"}", key()), 409, null);
        for (String email : List.of("brand@demo.test", "creator@demo.test")) {
            expect(login(email, DEMO_PASSWORD), 200, null);
            assertThat(list(call("GET", "/notifications", null), "$.content[*].title")).contains("Order cancelled by our team");
        }
    }

    // ---------- Account settings (v2.2) ----------

    @Test
    void changesThePasswordAndSignsOutOtherDevices() throws Exception {
        expect(login("creator@demo.test", DEMO_PASSWORD), 200, null);
        String otherDevice = refreshCookie;
        expect(login("creator@demo.test", DEMO_PASSWORD), 200, null); // a second device
        String thisDevice = refreshCookie;
        Res wrong = expect(call("POST", "/me/password", "{\"currentPassword\":\"wrong-password\",\"newPassword\":\"Newpass123!\"}"), 422, "VALIDATION_FAILED");
        assertThat(list(wrong, "$.errors[*].field")).containsExactly("currentPassword");
        expect(call("POST", "/me/password", "{\"currentPassword\":\"" + DEMO_PASSWORD + "\",\"newPassword\":\"short\"}"), 422, "VALIDATION_FAILED");
        expect(call("POST", "/me/password", "{\"currentPassword\":\"" + DEMO_PASSWORD + "\",\"newPassword\":\"Newpass123!\"}"), 204, null);

        // The other device is signed out; this one keeps working.
        accessToken = null;
        refreshCookie = otherDevice;
        assertThat(call("POST", "/auth/refresh", null).status()).isEqualTo(401);
        refreshCookie = thisDevice;
        expect(call("POST", "/auth/refresh", null), 200, null);

        signOutLocally();
        expect(login("creator@demo.test", DEMO_PASSWORD), 401, "INVALID_CREDENTIALS");
        assertThat(expect(login("creator@demo.test", "Newpass123!"), 200, null).str("$.user.email")).isEqualTo("creator@demo.test");
        assertThat(outbox.findAll().stream().anyMatch(m -> "Your password was changed".equals(m.getSubject()) && "creator@demo.test".equals(m.getToAddress()))).isTrue();
    }

    @Test
    void signsOutOtherDevicesOnRequest() throws Exception {
        expect(login("brand@demo.test", DEMO_PASSWORD), 200, null);
        String first = refreshCookie;
        expect(login("brand@demo.test", DEMO_PASSWORD), 200, null);
        expect(login("brand@demo.test", DEMO_PASSWORD), 200, null);
        Res r = expect(call("POST", "/me/sessions/revoke-others", null), 200, null);
        assertThat(num(r.get("$.signedOut"))).isGreaterThanOrEqualTo(2);
        String mine = refreshCookie;
        accessToken = null;
        refreshCookie = first;
        assertThat(call("POST", "/auth/refresh", null).status()).isEqualTo(401);
        refreshCookie = mine;
        expect(call("POST", "/auth/refresh", null), 200, null);
    }

    @Test
    void changesTheEmailWhichMustBeVerifiedAgain() throws Exception {
        expect(login("brand@demo.test", DEMO_PASSWORD), 200, null);
        expect(call("POST", "/me/email", "{\"newEmail\":\"creator@demo.test\",\"currentPassword\":\"" + DEMO_PASSWORD + "\"}"), 409, "EMAIL_TAKEN");
        expect(call("POST", "/me/email", "{\"newEmail\":\"brand@demo.test\",\"currentPassword\":\"" + DEMO_PASSWORD + "\"}"), 422, "VALIDATION_FAILED");
        expect(call("POST", "/me/email", "{\"newEmail\":\"not-an-email\",\"currentPassword\":\"" + DEMO_PASSWORD + "\"}"), 422, "VALIDATION_FAILED");
        expect(call("POST", "/me/email", "{\"newEmail\":\"maya@saltbay.example.com\",\"currentPassword\":\"wrong\"}"), 422, "VALIDATION_FAILED");
        Res me = expect(call("POST", "/me/email", "{\"newEmail\":\"Maya@Saltbay.example.com\",\"currentPassword\":\"" + DEMO_PASSWORD + "\"}"), 200, null);
        assertThat(me.str("$.email")).isEqualTo("maya@saltbay.example.com");
        assertThat((Boolean) me.get("$.emailVerified")).isFalse();
        var sent = outbox.findAll();
        assertThat(sent.stream().anyMatch(m -> "maya@saltbay.example.com".equals(m.getToAddress()) && "Confirm your email address".equals(m.getSubject()))).isTrue();
        assertThat(sent.stream().anyMatch(m -> "brand@demo.test".equals(m.getToAddress()) && "Your sign-in email was changed".equals(m.getSubject()))).isTrue();
        signOutLocally();
        expect(login("maya@saltbay.example.com", DEMO_PASSWORD), 200, null);
    }

    @Test
    void exportsTheUsersDataWithoutSecrets() throws Exception {
        expect(login("brand@demo.test", DEMO_PASSWORD), 200, null);
        Res data = expect(call("GET", "/me/export", null), 200, null);
        assertThat(list(data, "$.orders")).isNotEmpty();
        assertThat(data.body()).doesNotContain("passwordHash").doesNotContain("googleSub");
        assertThat(data.str("$.account.email")).isEqualTo("brand@demo.test");
        assertThat(data.str("$.brandProfile.companyName")).isEqualTo("Saltbay Supply Co.");
        assertThat(list(data, "$.savedPaymentMethods")).isNotEmpty();
        assertThat(list(data, "$.messagesSent")).isNotEmpty();

        expect(login("creator@demo.test", DEMO_PASSWORD), 200, null);
        Res leo = expect(call("GET", "/me/export", null), 200, null);
        assertThat(leo.str("$.creatorProfile.username")).isEqualTo("leomakes");
        assertThat(leo.str("$.payoutAccount.panMasked")).doesNotContain("ABCDE1234F");
        assertThat(leo.get("$.brandProfile")).isNull();
    }

    @Test
    void deletesAnAccountAfter30DaysUnlessCancelledAndOpenOrdersBlockIt() throws Exception {
        expect(login("brand@demo.test", DEMO_PASSWORD), 200, null);
        Res blocked = expect(call("POST", "/me/deletion", "{\"currentPassword\":\"" + DEMO_PASSWORD + "\"}"), 409, "OPEN_ORDERS");
        assertThat(blocked.str("$.detail")).matches("You have \\d+ open orders\\. Finish or cancel them before deleting your account\\.");
        expect(login("kabirfits@creators.demo.test", DEMO_PASSWORD), 200, null);
        expect(call("POST", "/me/deletion", "{\"currentPassword\":\"" + DEMO_PASSWORD + "\"}"), 409, "BALANCE_REMAINING");
        expect(login("admin@demo.test", DEMO_PASSWORD), 200, null);
        expect(call("POST", "/me/deletion", "{\"currentPassword\":\"" + DEMO_PASSWORD + "\"}"), 403, "ROLE_NOT_ALLOWED");

        signOutLocally();
        expect(call("POST", "/auth/register", "{\"role\":\"BRAND\",\"name\":\"Asha Rao\",\"email\":\"asha@example.com\",\"password\":\"Strongpass1!\",\"acceptTerms\":true}"), 201,
                null);
        expect(call("POST", "/me/deletion", "{\"currentPassword\":\"wrong\"}"), 422, "VALIDATION_FAILED");
        Res me = expect(call("POST", "/me/deletion", "{\"currentPassword\":\"Strongpass1!\",\"reason\":\"Testing\"}"), 200, null);
        assertThat(me.str("$.deletionScheduledFor")).isNotNull();
        assertThat(call("GET", "/me", null).str("$.deletionScheduledFor")).isNotNull();
        assertThat(expect(call("DELETE", "/me/deletion", null), 200, null).get("$.deletionScheduledFor")).isNull();
        expect(call("POST", "/me/deletion", "{\"currentPassword\":\"Strongpass1!\"}"), 200, null);
        String id = me.str("$.id");

        clock.advance(Duration.ofDays(16));
        expect(call("POST", "/dev/simulate-time", "{\"hours\":1}"), 200, null);
        assertThat(userRepo.findByPublicId(id).orElseThrow().getDeletedAt()).isNull(); // still in the grace period
        clock.advance(Duration.ofDays(15));
        expect(call("POST", "/dev/simulate-time", "{\"hours\":1}"), 200, null);
        User u = userRepo.findByPublicId(id).orElseThrow();
        assertThat(u.getName()).isEqualTo("Deleted user");
        assertThat(u.getEmail()).startsWith("deleted-").endsWith("@deleted.invalid");
        assertThat(u.getStatus().name()).isEqualTo("BANNED");
        assertThat(u.getPasswordHash()).isNull();
        assertThat(u.getDeletedAt()).isNotNull();
        expect(login("asha@example.com", "Strongpass1!"), 401, "INVALID_CREDENTIALS");
        expect(login("admin@demo.test", DEMO_PASSWORD), 200, null);
        assertThat(call("GET", "/admin/audit-logs?action=ACCOUNT_DELETION_REQUESTED", null).str("$.content[0].entityId")).isEqualTo(id);
    }
}
