package com.webinger.collab.finance.service;

import com.webinger.collab.common.web.ApiException;
import com.webinger.collab.creator.domain.CreatorProfile;
import com.webinger.collab.creator.service.CreatorService;
import com.webinger.collab.creator.service.PayoutAccountService;
import com.webinger.collab.ledger.service.LedgerLines.Account;
import com.webinger.collab.ledger.service.LedgerService;
import com.webinger.collab.ledger.service.LedgerService.EntryView;
import com.webinger.collab.order.service.OrderLookup;
import com.webinger.collab.order.service.OrderLookup.PaymentFacts;
import com.webinger.collab.payment.service.PaymentService;
import com.webinger.collab.payout.service.PayoutService;
import com.webinger.collab.payout.service.PayoutService.PayoutDto;
import com.webinger.collab.payout.service.PayoutService.PayoutFacts;
import com.webinger.collab.plan.service.PlanService;
import com.webinger.collab.plan.service.PlanService.InvoiceDto;
import com.webinger.collab.security.AuthUser;
import com.webinger.collab.user.domain.Role;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin finance dashboard (v3.4), ported from the mock's handlers/finance.ts: flows and balances from the double-entry
 * ledger, payouts that need attention (failed bank transfers, retried through {@link PayoutService}), and
 * reconciliation of the ledger against the payment, payout and subscription records. Read-only: it never moves money.
 */
@Service
public class FinanceService {
    /** Razorpay refunds payments that stay uncaptured too long; keep holds well inside that. */
    public static final int STALE_AUTH_DAYS = 5;

    private final LedgerService ledger;
    private final OrderLookup orders;
    private final PayoutService payouts;
    private final PlanService plans;
    private final PaymentService payments;
    private final CreatorService creators;
    private final PayoutAccountService accounts;
    private final Clock clock;

    public FinanceService(LedgerService ledger, OrderLookup orders, PayoutService payouts, PlanService plans, PaymentService payments, CreatorService creators,
            PayoutAccountService accounts, Clock clock) {
        this.ledger = ledger;
        this.orders = orders;
        this.payouts = payouts;
        this.plans = plans;
        this.payments = payments;
        this.creators = creators;
        this.accounts = accounts;
        this.clock = clock;
    }

    public record Flows(long gmvCents, long ordersCaptured, long subscriptionsCents, long platformRevenueCents, long refundsCents, long promotionsCents,
            long gstCollectedCents, long taxWithheldCents, long paidOutCents, long payoutFeesCents) {}

    public record Balances(long escrowCents, long creatorBalancesCents, long gstPayableCents, long taxWithheldCents, long authorisedHoldsCents) {}

    public record Month(String month, long gmvCents, long revenueCents, long refundsCents) {}

    public record AttentionPayout(String id, long amountCents, long feeCents, String speed, String destinationLabel, String status, Instant createdAt, Instant arrivalDate,
            String failureReason, String creatorName, String creatorUsername, String accountStatus, String retriedAs) {}

    public record InTransit(long count, long cents) {}

    public record Check(String id, String label, boolean ok, String detail) {}

    public record Mismatch(String check, String ref, long expectedCents, long actualCents, String note) {}

    public record Reconciliation(Instant checkedAt, boolean ok, List<Check> checks, List<Mismatch> mismatches) {}

    public record Overview(int days, Instant from, Instant to, Flows flows, Balances balances, List<Month> byMonth, List<AttentionPayout> payoutsNeedingAttention,
            InTransit inTransit, Reconciliation reconciliation) {}

    // ---------- Sums over ledger lines (debit-positive, as in the mock) ----------

    private static long net(List<EntryView> l, Account a, Predicate<EntryView> pick) {
        return l.stream().filter(e -> e.account() == a && pick.test(e)).mapToLong(e -> e.debitCents() - e.creditCents()).sum();
    }

    private static long net(List<EntryView> l, Account a) {
        return net(l, a, e -> true);
    }

    private static long debits(List<EntryView> l, Account a, Predicate<EntryView> pick) {
        return l.stream().filter(e -> e.account() == a && pick.test(e)).mapToLong(EntryView::debitCents).sum();
    }

    private static long debits(List<EntryView> l, Account a) {
        return debits(l, a, e -> true);
    }

    private static long credits(List<EntryView> l, Account a, Predicate<EntryView> pick) {
        return l.stream().filter(e -> e.account() == a && pick.test(e)).mapToLong(EntryView::creditCents).sum();
    }

    private static boolean inEscrow(PaymentFacts o) {
        return "IN_PROGRESS".equals(o.status()) || "DELIVERED".equals(o.status()) || "DISPUTED".equals(o.status());
    }

    private static String plural(int n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }

    // ---------- Reconciliation ----------

    private Reconciliation reconcile(List<EntryView> all, List<PaymentFacts> orderFacts, List<PayoutFacts> payoutFacts, Instant now) {
        Map<String, List<EntryView>> byRef = all.stream().collect(Collectors.groupingBy(EntryView::ref));
        java.util.function.Function<String, List<EntryView>> of = ref -> byRef.getOrDefault(ref, List.of());
        List<Mismatch> mismatches = new ArrayList<>();
        List<Check> checks = new ArrayList<>();
        java.util.function.BiConsumer<String[], List<Mismatch>> add = (meta, found) -> {
            mismatches.addAll(found);
            checks.add(new Check(meta[0], meta[1], found.isEmpty(), found.isEmpty() ? meta[2] : plural(found.size(), "mismatch", "mismatches")));
        };

        // 1. Every transaction sums to zero.
        Map<String, Long> byTxn = new LinkedHashMap<>();
        for (EntryView e : all) byTxn.merge(e.txnId(), e.debitCents() - e.creditCents(), Long::sum);
        add.accept(new String[] { "ledger-balanced", "Every ledger transaction sums to zero", byTxn.size() + " transactions" },
                byTxn.entrySet().stream().filter(x -> x.getValue() != 0).map(x -> new Mismatch("ledger-balanced", x.getKey(), 0, x.getValue(), "Debits and credits differ"))
                        .toList());

        // 2. What the brand was charged (net of refunds) is in BRAND_CHARGE.
        List<PaymentFacts> paid = orderFacts.stream().filter(o -> "CAPTURED".equals(o.paymentStatus()) || "REFUNDED".equals(o.paymentStatus())).toList();
        add.accept(new String[] { "payments-captured", "Captured payments match the ledger", paid.size() + " captured orders" }, paid.stream().map(o -> {
            long expected = o.paymentAmountCents() - o.refundedCents();
            long actual = -net(of.apply(o.publicId()), Account.BRAND_CHARGE);
            return expected == actual ? null : new Mismatch("payments-captured", o.publicId(), expected, actual, "Brand charge in the ledger differs from the payment record");
        }).filter(x -> x != null).toList());

        // 3. Escrow holds the full total of accepted, unfinished orders, and nothing else.
        add.accept(new String[] { "escrow-open-orders", "Escrow equals accepted, unfinished orders", orderFacts.stream().filter(FinanceService::inEscrow).count() + " orders in escrow" },
                orderFacts.stream().map(o -> {
                    long expected = inEscrow(o) ? o.totalCents() : 0;
                    long actual = net(of.apply(o.publicId()), Account.ESCROW);
                    return expected == actual ? null
                            : new Mismatch("escrow-open-orders", o.publicId(), expected, actual, "Order is " + o.status().toLowerCase().replace('_', ' '));
                }).filter(x -> x != null).toList());

        // 4. Each payout's net amount is in PAYOUT (a failed one nets to zero).
        add.accept(new String[] { "payouts", "Payouts match the ledger", payoutFacts.size() + " payouts" }, payoutFacts.stream().map(f -> {
            PayoutDto p = f.payout();
            long expected = "FAILED".equals(p.status()) ? 0 : p.amountCents() - p.feeCents();
            long actual = net(of.apply("payout_" + p.id()), Account.PAYOUT);
            return expected == actual ? null : new Mismatch("payouts", p.id(), expected, actual, "Payout amount differs from the ledger");
        }).filter(x -> x != null).toList());

        // 5. Each plan invoice's total was charged.
        List<InvoiceDto> invoices = plans.allInvoices();
        add.accept(new String[] { "subscriptions", "Plan invoices match the ledger", invoices.size() + " invoices" }, invoices.stream().map(i -> {
            long expected = i.priceCents() + i.gstCents();
            long actual = credits(of.apply("sub_" + i.id()), Account.BRAND_CHARGE, e -> true);
            return expected == actual ? null : new Mismatch("subscriptions", i.number(), expected, actual, "Invoice total differs from the charge");
        }).filter(x -> x != null).toList());

        // 6. The amount paid in Checkout is the order's payment amount.
        Map<String, PaymentFacts> byId = orderFacts.stream().collect(Collectors.toMap(PaymentFacts::publicId, o -> o));
        List<PaymentService.UsedSession> sessions = payments.usedOrderSessions();
        add.accept(new String[] { "razorpay-amounts", "Razorpay payments match their orders", sessions.size() + " Checkout payments" }, sessions.stream().map(s -> {
            PaymentFacts o = byId.get(s.orderRef());
            return o == null || o.paymentAmountCents() == s.amountCents() ? null
                    : new Mismatch("razorpay-amounts", o.publicId(), s.amountCents(), o.paymentAmountCents(), "Razorpay order " + s.razorpayOrderId());
        }).filter(x -> x != null).toList());

        // 7. No authorisation is held long enough for Razorpay to refund it on its own.
        List<PaymentFacts> holds = orderFacts.stream().filter(o -> "PENDING_ACCEPTANCE".equals(o.status())).toList();
        Instant staleBefore = now.minus(Duration.ofDays(STALE_AUTH_DAYS));
        add.accept(new String[] { "stale-authorisations", "No payment held uncaptured for more than " + STALE_AUTH_DAYS + " days", holds.size() + " holds, all recent" },
                holds.stream().filter(o -> o.createdAt().isBefore(staleBefore))
                        .map(o -> new Mismatch("stale-authorisations", o.publicId(), 0, o.paymentAmountCents(), "Razorpay may auto-refund it; expire or capture the order")).toList());

        return new Reconciliation(now, mismatches.isEmpty(), checks, mismatches);
    }

    /** The 7 checks over everything, for the monitoring job (no admin needed: it reports a count, never data). */
    @Transactional(readOnly = true)
    public Reconciliation reconcileNow() {
        return reconcile(ledger.allEntries(), orders.paymentFacts(), payouts.allPayouts(), clock.instant());
    }

    // ---------- Overview ----------

    /** GET /admin/finance?days= (1–365, default 30). */
    @Transactional(readOnly = true)
    public Overview overview(AuthUser me, String daysParam) {
        if (me.role() != Role.ADMIN) throw new ApiException(HttpStatus.FORBIDDEN, "Admins only.", "ROLE_NOT_ALLOWED");
        int days;
        try {
            days = daysParam == null || daysParam.isBlank() ? 30 : (int) Double.parseDouble(daysParam);
        } catch (NumberFormatException e) {
            days = 30;
        }
        if (days == 0) days = 30;
        days = Math.min(365, Math.max(1, days));
        Instant to = clock.instant();
        Instant from = to.minus(Duration.ofDays(days));
        List<EntryView> all = ledger.allEntries();
        List<EntryView> window = all.stream().filter(e -> !e.createdAt().isBefore(from)).toList();
        List<PaymentFacts> orderFacts = orders.paymentFacts();
        List<PayoutFacts> payoutFacts = payouts.allPayouts();

        long payoutFees = payoutFacts.stream().map(PayoutFacts::payout).filter(p -> !p.createdAt().isBefore(from) && !"FAILED".equals(p.status()))
                .mapToLong(PayoutDto::feeCents).sum();
        Flows flows = new Flows(debits(window, Account.ESCROW), window.stream().filter(e -> e.account() == Account.ESCROW && e.debitCents() > 0).count(),
                credits(window, Account.BRAND_CHARGE, e -> e.ref().startsWith("sub_")), net(window, Account.PLATFORM_REVENUE), debits(window, Account.BRAND_CHARGE),
                -net(window, Account.PROMOTIONS), debits(window, Account.GST_PAYABLE), debits(window, Account.TAX_WITHHELD), net(window, Account.PAYOUT), payoutFees);
        Balances balances = new Balances(net(all, Account.ESCROW), net(all, Account.CREATOR_BALANCE), net(all, Account.GST_PAYABLE), net(all, Account.TAX_WITHHELD),
                orderFacts.stream().filter(o -> "PENDING_ACCEPTANCE".equals(o.status())).mapToLong(PaymentFacts::paymentAmountCents).sum());

        YearMonth current = YearMonth.from(to.atZone(ZoneOffset.UTC));
        List<Month> byMonth = new ArrayList<>();
        for (int i = 5; i >= 0; i--) {
            YearMonth m = current.minusMonths(i);
            Predicate<EntryView> in = e -> YearMonth.from(e.createdAt().atZone(ZoneOffset.UTC)).equals(m);
            byMonth.add(new Month(m.toString(), debits(all, Account.ESCROW, in), net(all, Account.PLATFORM_REVENUE, in), debits(all, Account.BRAND_CHARGE, in)));
        }

        List<PayoutFacts> failed = new ArrayList<>(payoutFacts.stream().filter(f -> "FAILED".equals(f.payout().status())).toList());
        failed.sort(Comparator.comparing((PayoutFacts f) -> f.retriedAs() != null).thenComparing(f -> f.payout().createdAt(), Comparator.reverseOrder()));
        Set<Long> creatorIds = new HashSet<>(failed.stream().map(PayoutFacts::creatorUserId).toList());
        Map<Long, CreatorProfile> people = creatorIds.isEmpty() ? new HashMap<>() : creators.profilesOfUsers(creatorIds);
        List<AttentionPayout> attention = failed.stream().map(f -> {
            PayoutDto p = f.payout();
            CreatorProfile c = people.get(f.creatorUserId());
            String accountStatus = c == null ? null : accounts.accountOf(c.getId()).map(a -> a.status()).orElse(null);
            return new AttentionPayout(p.id(), p.amountCents(), p.feeCents(), p.speed(), p.destinationLabel(), p.status(), p.createdAt(), p.arrivalDate(), p.failureReason(),
                    c == null || c.getDisplayName() == null ? "Creator" : c.getDisplayName(), c == null ? null : c.getUsername(), accountStatus, f.retriedAs());
        }).toList();
        List<PayoutDto> transit = payoutFacts.stream().map(PayoutFacts::payout).filter(p -> "IN_TRANSIT".equals(p.status())).toList();

        return new Overview(days, from, to, flows, balances, byMonth, attention,
                new InTransit(transit.size(), transit.stream().mapToLong(p -> p.amountCents() - p.feeCents()).sum()), reconcile(all, orderFacts, payoutFacts, to));
    }
}
