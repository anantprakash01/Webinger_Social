package com.webinger.collab.finance;

import static org.assertj.core.api.Assertions.assertThat;

import com.webinger.collab.ledger.service.LedgerLines.Account;
import com.webinger.collab.ledger.service.LedgerService;
import com.webinger.collab.order.domain.Order;
import com.webinger.collab.order.repository.OrderRepository;
import com.webinger.collab.order.service.OrderStateMachine.PaymentStatus;
import com.webinger.collab.support.ApiTest;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Admin finance dashboard (v3.4), ported from frontend/src/api/mock/handlers/finance.test.ts. */
class FinanceApiTest extends ApiTest {
    static final AtomicInteger KEYS = new AtomicInteger();

    @Autowired
    LedgerService ledger;

    @Autowired
    OrderRepository orderRepo;

    static String key() {
        return "finance-key-" + KEYS.incrementAndGet();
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

    long accountTotal(Account a) {
        return ledger.allEntries().stream().filter(e -> e.account() == a).mapToLong(e -> e.debitCents() - e.creditCents()).sum();
    }

    @Test
    void reportsFlowsAndBalancesFromTheLedgerAndEveryReconciliationCheckPassesOnTheSeed() throws Exception {
        asAdmin();
        Res f = expect(call("GET", "/admin/finance?days=365", null), 200, null);
        assertThat(num(f.get("$.days"))).isEqualTo(365);
        assertThat(num(f.get("$.balances.escrowCents"))).isEqualTo(accountTotal(Account.ESCROW));
        assertThat(num(f.get("$.balances.creatorBalancesCents"))).isEqualTo(accountTotal(Account.CREATOR_BALANCE));
        assertThat(num(f.get("$.balances.authorisedHoldsCents"))).isGreaterThan(0);
        assertThat(num(f.get("$.flows.gmvCents"))).isGreaterThan(0);
        assertThat(num(f.get("$.flows.subscriptionsCents"))).isGreaterThan(0);
        assertThat(num(f.get("$.flows.platformRevenueCents"))).isGreaterThan(0);
        assertThat(list(f, "$.byMonth")).hasSize(6);
        assertThat(list(f, "$.reconciliation.checks[*].id")).containsExactly("ledger-balanced", "payments-captured", "escrow-open-orders", "payouts", "subscriptions",
                "razorpay-amounts", "stale-authorisations");
        assertThat(list(f, "$.reconciliation.mismatches")).as(f.body()).isEmpty();
        assertThat((Boolean) f.get("$.reconciliation.ok")).isTrue();
        assertThat(list(f, "$.reconciliation.checks[*].ok")).allMatch(Boolean.TRUE::equals);
        // The default window is 30 days.
        assertThat(num(call("GET", "/admin/finance", null).get("$.days"))).isEqualTo(30);
        assertThat(num(call("GET", "/admin/finance?days=9999", null).get("$.days"))).isEqualTo(365);
    }

    @Test
    void flagsALedgerThatDoesNotMatchThePaymentRecord() throws Exception {
        asAdmin();
        Order o = orderRepo.findAll().stream().filter(x -> x.getPaymentStatus() == PaymentStatus.CAPTURED).findFirst().orElseThrow();
        o.setPaymentAmountCents(o.getPaymentAmountCents() + 100);
        orderRepo.saveAndFlush(o);
        Res f = call("GET", "/admin/finance", null);
        assertThat((Boolean) f.get("$.reconciliation.ok")).isFalse();
        assertThat(list(f, "$.reconciliation.mismatches[?(@.check == 'payments-captured')].ref")).contains(o.getPublicId());
        assertThat(list(f, "$.reconciliation.mismatches[?(@.ref == '" + o.getPublicId() + "' && @.check == 'payments-captured')].expectedCents"))
                .containsExactly((int) (o.getPaymentAmountCents() - o.getPaymentRefundedCents()));
        assertThat(list(f, "$.reconciliation.checks[?(@.id == 'payments-captured')].detail")).containsExactly("1 mismatch");
    }

    @Test
    void listsTheFailedPayoutAndAnAdminRetriesItOnceFromTheReturnedBalance() throws Exception {
        asAdmin();
        Res f = call("GET", "/admin/finance", null);
        assertThat(list(f, "$.payoutsNeedingAttention")).hasSize(1);
        assertThat(f.str("$.payoutsNeedingAttention[0].status")).isEqualTo("FAILED");
        assertThat(f.str("$.payoutsNeedingAttention[0].accountStatus")).isEqualTo("VERIFIED");
        assertThat(f.str("$.payoutsNeedingAttention[0].creatorUsername")).isEqualTo("kabirfits");
        assertThat(f.str("$.payoutsNeedingAttention[0].failureReason")).startsWith("Bank rejected the transfer");
        assertThat(f.get("$.payoutsNeedingAttention[0].retriedAs")).isNull();
        String id = f.str("$.payoutsNeedingAttention[0].id");
        long amount = num(f.get("$.payoutsNeedingAttention[0].amountCents"));
        assertThat(ledger.balance("payout_" + id, Account.PAYOUT)).isZero();

        String k = key();
        Res again = expect(call("POST", "/admin/payouts/" + id + "/retry", null, k), 200, null);
        assertThat(num(again.get("$.amountCents"))).isEqualTo(amount);
        assertThat(again.str("$.speed")).isEqualTo("STANDARD");
        assertThat(again.str("$.status")).isEqualTo("IN_TRANSIT");
        // Same key: the same payout, not a second one.
        assertThat(expect(call("POST", "/admin/payouts/" + id + "/retry", null, k), 200, null).str("$.id")).isEqualTo(again.str("$.id"));
        expect(call("POST", "/admin/payouts/" + id + "/retry", null, key()), 409, "ALREADY_RETRIED");
        expect(call("POST", "/admin/payouts/" + again.str("$.id") + "/retry", null, key()), 409, "NOT_FAILED");
        expect(call("POST", "/admin/payouts/pout_nothing/retry", null, key()), 404, "NOT_FOUND");

        Res after = call("GET", "/admin/finance", null);
        assertThat(after.str("$.payoutsNeedingAttention[0].retriedAs")).isEqualTo(again.str("$.id"));
        assertThat(num(after.get("$.inTransit.count"))).isGreaterThanOrEqualTo(1);
        assertThat((Boolean) after.get("$.reconciliation.ok")).as(after.body()).isTrue();
        assertThat(ledger.unbalancedTransactions()).isEmpty();
        assertThat(num(call("GET", "/admin/audit-logs?action=PAYOUT_RETRIED", null).get("$.totalElements"))).isEqualTo(1);
    }

    @Test
    void isAdminOnly() throws Exception {
        expect(login("brand@demo.test", DEMO_PASSWORD), 200, null);
        expect(call("GET", "/admin/finance", null), 403, "ROLE_NOT_ALLOWED");
        expect(call("POST", "/admin/payouts/pout_x/retry", null, key()), 403, "ROLE_NOT_ALLOWED");
    }
}
