package com.webinger.collab.notification.service;

import com.webinger.collab.common.Ulid;
import com.webinger.collab.common.realtime.RealtimePublisher;
import com.webinger.collab.common.web.ApiException;
import com.webinger.collab.common.web.FieldCheck;
import com.webinger.collab.messaging.MessagingService;
import com.webinger.collab.notification.domain.Notification;
import com.webinger.collab.notification.domain.NotificationPrefs;
import com.webinger.collab.notification.repository.NotificationPrefsRepository;
import com.webinger.collab.notification.repository.NotificationRepository;
import com.webinger.collab.security.AuthUser;
import com.webinger.collab.user.domain.User;
import com.webinger.collab.user.service.UserService;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Notifications (FR-52, FR-53), ported from the mock's deliver.ts and handlers/chat.ts. {@link #deliver} is the one
 * way to notify someone: in-app always (and pushed on /user/queue/notifications), plus email, SMS and WhatsApp per
 * the person's preferences for that category. SMS and WhatsApp wait in the outbox until a provider is chosen.
 */
@Service
public class NotificationService {
    public static final List<String> CATEGORIES = List.of("ORDERS", "CAMPAIGNS", "PAYOUTS", "ACCOUNT", "PRODUCT_NEWS");
    private static final Pattern INDIAN_MOBILE = Pattern.compile("^\\+91[6-9]\\d{9}$");

    private final NotificationRepository notifications;
    private final NotificationPrefsRepository prefs;
    private final MessagingService messaging;
    private final RealtimePublisher realtime;
    private final UserService users;
    private final Clock clock;

    public NotificationService(NotificationRepository notifications, NotificationPrefsRepository prefs, MessagingService messaging, RealtimePublisher realtime,
            UserService users, Clock clock) {
        this.notifications = notifications;
        this.prefs = prefs;
        this.messaging = messaging;
        this.realtime = realtime;
        this.users = users;
        this.clock = clock;
    }

    public record NotificationDto(String id, String type, String title, String body, String link, boolean read, Instant createdAt) {}

    public record NotificationPage(List<NotificationDto> content, int page, int size, long totalElements, int totalPages, long unreadCount) {}

    public record MarkRead(List<String> ids, Boolean all) {}

    public record CategoryChannels(String category, Boolean email, Boolean sms, Boolean whatsapp) {}

    public record Preferences(String phone, List<CategoryChannels> categories) {}

    static NotificationDto toDto(Notification n) {
        return new NotificationDto(n.getPublicId(), n.getType(), n.getTitle(), n.getBody(), n.getLink(), n.getReadAt() != null, n.getCreatedAt());
    }

    // ---------- Delivering ----------

    /** Notifies one person: in-app, pushed live, and by email / SMS / WhatsApp as they chose for `category`. */
    @Transactional
    public void deliver(Long userId, String type, String title, String body, String link, String category) {
        requireCategory(category);
        Instant now = clock.instant();
        Notification n = new Notification();
        n.setPublicId(Ulid.next(now.toEpochMilli()));
        n.setUserId(userId);
        n.setType(type);
        n.setTitle(truncate(title, 200));
        n.setBody(truncate(body, 1000));
        n.setLink(link);
        n.setCreatedAt(now);
        notifications.save(n);
        User u = users.get(userId);
        realtime.toUser(u.getPublicId(), RealtimePublisher.NOTIFICATIONS, toDto(n));
        if (u.getDeletedAt() != null) return;
        Map<String, Channel> mine = channelsOf(userId);
        Channel c = mine.get(category);
        if (c.email()) messaging.email(u.getEmail(), title, body, link);
        String phone = prefs.findById(userId).map(NotificationPrefs::getPhone).orElse(null);
        if (phone == null) return;
        if (c.sms()) messaging.send("SMS", phone, title, "Webinger Collab: " + title + (link == null ? "" : " — open the app: " + link), link);
        if (c.whatsapp()) messaging.send("WHATSAPP", phone, title, "*" + title + "*\n" + body, link);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    private record Channel(boolean email, boolean sms, boolean whatsapp) {}

    /** Defaults: email for everything except product news; SMS and WhatsApp off until a number is added. */
    private Map<String, Channel> channelsOf(Long userId) {
        Map<String, Channel> out = new LinkedHashMap<>();
        CATEGORIES.forEach(c -> out.put(c, new Channel(!"PRODUCT_NEWS".equals(c), false, false)));
        prefs.findById(userId).ifPresent(p -> p.getChannels().forEach(x -> out.put(x.getCategory(), new Channel(x.isEmail(), x.isSms(), x.isWhatsapp()))));
        return out;
    }

    // ---------- Reading (FR-52) ----------

    @Transactional(readOnly = true)
    public NotificationPage list(AuthUser me, Map<String, String> q) {
        int page = Math.max(0, parseIntOr(q.get("page"), 0));
        int size = Math.min(50, Math.max(1, parseIntOr(q.get("size"), 20)));
        boolean unreadOnly = "true".equals(q.get("unreadOnly"));
        Page<Notification> p = unreadOnly ? notifications.findByUserIdAndReadAtIsNullOrderByCreatedAtDescIdDesc(me.userId(), PageRequest.of(page, size))
                : notifications.findByUserIdOrderByCreatedAtDescIdDesc(me.userId(), PageRequest.of(page, size));
        return new NotificationPage(p.getContent().stream().map(NotificationService::toDto).toList(), page, size, p.getTotalElements(), p.getTotalPages(),
                notifications.countByUserIdAndReadAtIsNull(me.userId()));
    }

    private static int parseIntOr(String s, int fallback) {
        try {
            return s == null ? fallback : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** POST /notifications/read: some ids, or all. */
    @Transactional
    public void markRead(AuthUser me, MarkRead in) {
        boolean all = in != null && Boolean.TRUE.equals(in.all());
        List<String> ids = in == null || in.ids() == null ? List.of() : in.ids();
        if (!all && ids.isEmpty()) throw FieldCheck.invalid("ids", "Send ids, or all: true.");
        if (ids.size() > 100) throw FieldCheck.invalid("ids", "Send at most 100 ids.");
        Instant now = clock.instant();
        if (all) notifications.markAllRead(me.userId(), now);
        else notifications.markRead(me.userId(), ids, now);
    }

    // ---------- Preferences (FR-53) ----------

    @Transactional(readOnly = true)
    public Preferences preferences(AuthUser me) {
        Map<String, Channel> c = channelsOf(me.userId());
        return new Preferences(prefs.findById(me.userId()).map(NotificationPrefs::getPhone).orElse(null),
                CATEGORIES.stream().map(k -> new CategoryChannels(k, c.get(k).email(), c.get(k).sms(), c.get(k).whatsapp())).toList());
    }

    /** Indian mobile: +91 and 10 digits starting 6–9. Accepts spaces/dashes, a bare 10-digit number, 91… or 0…. */
    static String normalisePhone(String raw) {
        String d = raw.replaceAll("[\\s()-]", "");
        if (d.matches("^[6-9]\\d{9}$")) return "+91" + d;
        if (d.matches("^91[6-9]\\d{9}$")) return "+" + d;
        if (d.matches("^0[6-9]\\d{9}$")) return "+91" + d.substring(1);
        return d;
    }

    @Transactional
    public Preferences savePreferences(AuthUser me, Preferences in) {
        FieldCheck c = new FieldCheck();
        String phone = in.phone() == null || in.phone().isBlank() ? null : normalisePhone(in.phone().trim());
        if (phone != null && !INDIAN_MOBILE.matcher(phone).matches()) c.fail("phone", "Enter a 10-digit Indian mobile number.");
        List<CategoryChannels> cats = in.categories() == null ? List.of() : in.categories();
        if (cats.size() > CATEGORIES.size()) c.fail("categories", "Too many categories.");
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < cats.size(); i++) {
            CategoryChannels x = cats.get(i);
            if (x == null || !CATEGORIES.contains(x.category()) || !seen.add(x.category())) c.fail("categories." + i + ".category", "Choose a category.");
            else if (x.email() == null || x.sms() == null || x.whatsapp() == null) c.fail("categories." + i, "Choose each channel.");
        }
        if (phone == null && !c.has("phone") && cats.stream().anyMatch(x -> x != null && (Boolean.TRUE.equals(x.sms()) || Boolean.TRUE.equals(x.whatsapp())))) {
            c.fail("phone", "Add a mobile number for SMS or WhatsApp.");
        }
        c.throwIfAny();
        NotificationPrefs p = prefs.findById(me.userId()).orElseGet(() -> {
            NotificationPrefs n = new NotificationPrefs();
            n.setUserId(me.userId());
            return n;
        });
        p.setPhone(phone);
        // Categories left out are switched off entirely, as in the mock.
        List<NotificationPrefs.Channels> rows = new ArrayList<>();
        for (String k : CATEGORIES) {
            CategoryChannels x = cats.stream().filter(y -> k.equals(y.category())).findFirst().orElse(null);
            rows.add(x == null ? new NotificationPrefs.Channels(k, false, false, false) : new NotificationPrefs.Channels(k, x.email(), x.sms(), x.whatsapp()));
        }
        p.getChannels().clear();
        p.getChannels().addAll(rows);
        prefs.save(p);
        return preferences(me);
    }

    /** For admins reading another user's data later; refuses unknown categories early. */
    static void requireCategory(String category) {
        if (!CATEGORIES.contains(category)) throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Unknown notification category " + category, null);
    }
}
