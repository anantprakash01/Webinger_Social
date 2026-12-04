package com.webinger.collab.account.service;

import com.webinger.collab.audit.AuditService;
import com.webinger.collab.auth.service.AuthService;
import com.webinger.collab.auth.service.SessionService;
import com.webinger.collab.brand.service.BrandService;
import com.webinger.collab.chat.service.ChatService;
import com.webinger.collab.common.web.ApiException;
import com.webinger.collab.creator.service.CreatorService;
import com.webinger.collab.creator.service.PayoutAccountService;
import com.webinger.collab.ledger.service.LedgerService;
import com.webinger.collab.messaging.MessagingService;
import com.webinger.collab.notification.service.NotificationService;
import com.webinger.collab.order.service.OrderLookup;
import com.webinger.collab.order.service.OrderService;
import com.webinger.collab.payment.service.PaymentService;
import com.webinger.collab.payout.service.PayoutService;
import com.webinger.collab.security.AuthUser;
import com.webinger.collab.user.domain.Role;
import com.webinger.collab.user.domain.User;
import com.webinger.collab.user.domain.UserStatus;
import com.webinger.collab.user.service.UserService;
import com.webinger.collab.user.web.MeDto;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Account settings (launch-readiness phase A, contract v2.2), ported from the mock's handlers/account.ts: change the
 * password and the email, sign out other devices, download my data, and delete my account after a 30-day grace
 * period (DPDP Act / FR-06). Deleted accounts are anonymised; their orders, invoices and payouts stay (tax law).
 */
@Service
public class AccountService {
    public static final int DELETION_GRACE_DAYS = 30;

    private final UserService users;
    private final AuthService auth;
    private final SessionService sessions;
    private final PasswordEncoder passwords;
    private final MessagingService messages;
    private final AuditService audit;
    private final OrderLookup orderLookup;
    private final OrderService orders;
    private final LedgerService ledger;
    private final CreatorService creators;
    private final BrandService brands;
    private final PaymentService payments;
    private final PayoutAccountService payoutAccounts;
    private final PayoutService payouts;
    private final ChatService chat;
    private final NotificationService notifications;
    private final Clock clock;

    public AccountService(UserService users, AuthService auth, SessionService sessions, PasswordEncoder passwords, MessagingService messages, AuditService audit,
            OrderLookup orderLookup, OrderService orders, LedgerService ledger, CreatorService creators, BrandService brands, PaymentService payments,
            PayoutAccountService payoutAccounts, PayoutService payouts, ChatService chat, NotificationService notifications, Clock clock) {
        this.users = users;
        this.auth = auth;
        this.sessions = sessions;
        this.passwords = passwords;
        this.messages = messages;
        this.audit = audit;
        this.orderLookup = orderLookup;
        this.orders = orders;
        this.ledger = ledger;
        this.creators = creators;
        this.brands = brands;
        this.payments = payments;
        this.payoutAccounts = payoutAccounts;
        this.payouts = payouts;
        this.chat = chat;
        this.notifications = notifications;
        this.clock = clock;
    }

    /** Google-only accounts have no password; they confirm by being signed in. */
    private void checkPassword(User u, String password) {
        if (u.getPasswordHash() != null && (password == null || !passwords.matches(password, u.getPasswordHash()))) {
            throw ApiException.field(HttpStatus.UNPROCESSABLE_CONTENT, "Your current password is incorrect.", "VALIDATION_FAILED", "currentPassword", "Incorrect password.");
        }
    }

    /** POST /me/password: changes the password and signs out every other device. */
    @Transactional
    public void changePassword(AuthUser me, String currentPassword, String newPassword) {
        User u = users.get(me.userId());
        checkPassword(u, currentPassword);
        u.setPasswordHash(passwords.encode(newPassword));
        u.setUpdatedAt(clock.instant());
        sessions.revokeOthers(u.getId(), me.sessionId());
        messages.email(u.getEmail(), "Your password was changed",
                "Hi " + u.getName() + ", your Webinger Collab password was just changed. If this wasn't you, reset it now and contact us.", "/forgot-password");
    }

    /** POST /me/email: the new address must be verified again (orders need a verified email, FR-02). */
    @Transactional
    public MeDto changeEmail(AuthUser me, String newEmail, String currentPassword) {
        User u = users.get(me.userId());
        checkPassword(u, currentPassword);
        String email = newEmail.toLowerCase(Locale.ROOT);
        if (email.equals(u.getEmail())) {
            throw ApiException.field(HttpStatus.UNPROCESSABLE_CONTENT, "That is already your email.", "VALIDATION_FAILED", "newEmail", "That is already your email.");
        }
        if (users.findByEmail(email).isPresent()) {
            throw ApiException.field(HttpStatus.CONFLICT, "This email already has an account.", "EMAIL_TAKEN", "newEmail", "This email already has an account.");
        }
        String old = u.getEmail();
        u.setEmail(email);
        u.setEmailVerifiedAt(null);
        u.setUpdatedAt(clock.instant());
        messages.email(old, "Your sign-in email was changed",
                "Hi " + u.getName() + ", your Webinger Collab email was changed to " + email + ". If this wasn't you, contact us right away.", null);
        auth.sendVerification(u);
        return users.toMe(u, null);
    }

    public record SignedOut(int signedOut) {}

    /** POST /me/sessions/revoke-others: every session except this one. */
    @Transactional
    public SignedOut signOutOthers(AuthUser me) {
        return new SignedOut(sessions.revokeOthers(me.userId(), me.sessionId()));
    }

    // ---------- Download my data (DPDP right of access) ----------

    /** GET /me/export: everything we hold about the person, as JSON, without secrets (no password hash, no Google id). */
    @Transactional(readOnly = true)
    public Map<String, Object> export(AuthUser me) {
        User u = users.get(me.userId());
        Map<String, Object> account = new LinkedHashMap<>();
        account.put("id", u.getPublicId());
        account.put("email", u.getEmail());
        account.put("name", u.getName());
        account.put("role", u.getRole().name());
        account.put("status", u.getStatus().name());
        account.put("emailVerifiedAt", u.getEmailVerifiedAt());
        account.put("signInWithGoogle", u.getGoogleSub() != null);
        account.put("referralCode", u.getReferralCode());
        account.put("lastActiveAt", u.getLastActiveAt());
        account.put("deletionScheduledFor", u.getDeletionScheduledFor());
        account.put("createdAt", u.getCreatedAt());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("exportedAt", clock.instant());
        out.put("account", account);
        boolean creator = u.getRole() == Role.CREATOR;
        boolean brand = u.getRole() == Role.BRAND;
        // The creator's profile with socials, packages and portfolio; the payout account is masked.
        out.put("creatorProfile", creator ? creators.me(me) : null);
        out.put("payoutAccount", creator ? payoutAccounts.get(me).orElse(null) : null);
        out.put("brandProfile", brand ? brands.get(me) : null);
        out.put("savedPaymentMethods", brand ? payments.listMethods(me).content() : List.of());

        List<Object> mine = new ArrayList<>();
        List<Object> reviews = new ArrayList<>();
        if (brand || creator) {
            var page = orders.list(me, Map.of("size", "100"));
            for (var s : page.content()) {
                var d = orders.detail(me, s.id());
                mine.add(d);
                if (d.review() != null) reviews.add(d.review());
            }
        }
        out.put("orders", mine);
        out.put("reviews", reviews);
        out.put("messagesSent", chat.messagesSentBy(u.getId()));
        out.put("payouts", creator ? payouts.overview(me).payouts() : List.of());
        out.put("notifications", notifications.list(me, Map.of("size", "100")).content());
        return out;
    }

    // ---------- Delete my account (DPDP right to erasure) ----------

    public record DeletionRequest(String currentPassword, String reason) {}

    /** POST /me/deletion: in 30 days, unless cancelled; open orders and a creator's balance must be settled first. */
    @Transactional
    public MeDto requestDeletion(AuthUser me, DeletionRequest in) {
        DeletionRequest body = in == null ? new DeletionRequest(null, null) : in;
        if (body.reason() != null && body.reason().length() > 500) {
            throw ApiException.field(HttpStatus.UNPROCESSABLE_CONTENT, "Some fields need your attention.", "VALIDATION_FAILED", "reason", "Use at most 500 characters.");
        }
        User u = users.get(me.userId());
        checkPassword(u, body.currentPassword());
        long open = orderLookup.openOrdersOf(u.getId());
        if (open > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "You have " + open + " open order" + (open == 1 ? "" : "s") + ". Finish or cancel " + (open == 1 ? "it" : "them")
                    + " before deleting your account.", "OPEN_ORDERS");
        }
        if (u.getRole() == Role.CREATOR && ledger.creatorBalance(u.getId()) > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "Withdraw your available balance before deleting your account.", "BALANCE_REMAINING");
        }
        if (u.getRole() == Role.ADMIN) throw new ApiException(HttpStatus.FORBIDDEN, "Admin accounts are closed by another admin.", "ROLE_NOT_ALLOWED");
        Instant when = clock.instant().plus(Duration.ofDays(DELETION_GRACE_DAYS));
        u.setDeletionScheduledFor(when);
        u.setUpdatedAt(clock.instant());
        String day = when.toString().substring(0, 10);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("reason", body.reason());
        audit.record(u, "ACCOUNT_DELETION_REQUESTED", "USER", u.getPublicId(), "Deletion scheduled for " + day, null, after);
        messages.email(u.getEmail(), "Your account will be deleted",
                "Hi " + u.getName() + ", your Webinger Collab account will be deleted on " + day + ". Sign in and cancel before then if you change your mind.", "/settings");
        return users.toMe(u, null);
    }

    /** DELETE /me/deletion: keep the account. */
    @Transactional
    public MeDto cancelDeletion(AuthUser me) {
        User u = users.get(me.userId());
        u.setDeletionScheduledFor(null);
        u.setUpdatedAt(clock.instant());
        return users.toMe(u, null);
    }

    /**
     * Scheduled job: erase accounts whose grace period has passed. The person is anonymised and can no longer sign in;
     * orders, invoices and payouts stay (tax law). Returns how many accounts were erased.
     */
    @Transactional
    public int runDeletions() {
        Instant now = clock.instant();
        int n = 0;
        for (Long id : users.dueForDeletion(now).stream().map(User::getId).toList()) {
            // Revoking runs bulk updates that clear the persistence context, so the user is loaded again afterwards.
            sessions.revokeAll(id);
            User u = users.get(id);
            u.setName("Deleted user");
            u.setEmail("deleted-" + u.getPublicId().toLowerCase(Locale.ROOT) + "@deleted.invalid");
            u.setPasswordHash(null);
            u.setGoogleSub(null);
            u.setAvatarUrl(null);
            u.setStatus(UserStatus.BANNED);
            u.setDeletionScheduledFor(null);
            u.setDeletedAt(now);
            u.setUpdatedAt(now);
            if (u.getRole() == Role.CREATOR) creators.anonymise(u.getId());
            if (u.getRole() == Role.BRAND) brands.anonymise(u.getId());
            payments.deleteMethodsOf(u.getId());
            n++;
        }
        return n;
    }
}
