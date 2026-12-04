package com.webinger.collab.chat.service;

import com.webinger.collab.brand.service.BrandService;
import com.webinger.collab.brand.service.BrandService.BrandInfo;
import com.webinger.collab.chat.domain.Conversation;
import com.webinger.collab.chat.domain.Message;
import com.webinger.collab.chat.repository.ConversationRepository;
import com.webinger.collab.chat.repository.MessageRepository;
import com.webinger.collab.common.Ulid;
import com.webinger.collab.common.realtime.RealtimePublisher;
import com.webinger.collab.common.web.ApiException;
import com.webinger.collab.common.web.FieldCheck;
import com.webinger.collab.common.web.Urls;
import com.webinger.collab.creator.domain.CreatorProfile;
import com.webinger.collab.creator.service.CreatorService;
import com.webinger.collab.notification.service.NotificationService;
import com.webinger.collab.order.service.FeeService;
import com.webinger.collab.order.service.OrderChanged;
import com.webinger.collab.order.service.OrderLookup;
import com.webinger.collab.order.service.OrderLookup.OrderFacts;
import com.webinger.collab.security.AuthUser;
import com.webinger.collab.user.domain.Role;
import com.webinger.collab.user.domain.User;
import com.webinger.collab.user.domain.UserStatus;
import com.webinger.collab.user.service.UserService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Chat (FR-50, FR-51) and pre-booking inquiries (v3.0), ported from the mock's handlers/chat.ts. Every order gets
 * a conversation when it is placed. Contact details are masked before a message is stored until the order is
 * completed (always, for inquiries). New messages are pushed to the other side on /user/queue/messages.
 */
@Service
public class ChatService {
    public static final int MAX_MESSAGE_LENGTH = 2000;
    public static final int INQUIRY_WINDOW_DAYS = 30;
    private static final Set<String> ATTACHMENT_TYPES = Set.of("image/jpeg", "image/png", "image/webp", "application/pdf");

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final OrderLookup orders;
    private final CreatorService creators;
    private final BrandService brands;
    private final UserService users;
    private final NotificationService notifications;
    private final RealtimePublisher realtime;
    private final Clock clock;

    public ChatService(ConversationRepository conversations, MessageRepository messages, OrderLookup orders, CreatorService creators, BrandService brands,
            UserService users, NotificationService notifications, RealtimePublisher realtime, Clock clock) {
        this.conversations = conversations;
        this.messages = messages;
        this.orders = orders;
        this.creators = creators;
        this.brands = brands;
        this.users = users;
        this.notifications = notifications;
        this.realtime = realtime;
        this.clock = clock;
    }

    // ---------- DTOs (contract shapes) ----------

    public record Party(String name, String photoUrl, String username) {}

    public record Attachment(String url, String name, String contentType, Long sizeBytes) {}

    public record ChatMessage(String id, String conversationId, boolean mine, String senderName, String body, boolean masked, Attachment attachment, Instant createdAt,
            Instant readAt) {}

    public record ConversationDto(String id, String kind, String orderId, String orderTitle, String orderStatus, Party counterparty, ChatMessage lastMessage,
            long unreadCount, boolean contactsHidden, Instant updatedAt) {}

    public record ConversationList(List<ConversationDto> content, long unreadTotal) {}

    public record MessageList(List<ChatMessage> messages, boolean contactsHidden, Instant serverTime) {}

    public record MessageInput(String body, Attachment attachment) {}

    public record InquiryInput(String creatorUsername, String body) {}

    public record InquiryAllowance(String plan, int used, Integer limit, Instant resetsAt) {}

    // ---------- Opening conversations ----------

    /** Every new order gets its conversation (FR-50). */
    @EventListener
    public void onOrderChanged(OrderChanged e) {
        if (!"CREATE".equals(e.type())) return;
        OrderFacts o = orders.byPublicId(e.orderId()).orElseThrow();
        if (conversations.findByOrderId(o.id()).isPresent()) return;
        Conversation c = new Conversation();
        c.setPublicId(Ulid.next(clock.instant().toEpochMilli()));
        c.setOrderId(o.id());
        c.setBrandUserId(o.brandUserId());
        c.setCreatorUserId(o.creatorUserId());
        c.setCreatedAt(clock.instant());
        conversations.save(c);
    }

    /** The order's conversation id (OrderDetail.conversationId). */
    @Transactional(readOnly = true)
    public String conversationIdOfOrder(Long orderId) {
        return conversations.findByOrderId(orderId).map(Conversation::getPublicId).orElse("");
    }

    /** The brand's inquiry with a creator, if any (CreatorProfile.myInquiryId). */
    @Transactional(readOnly = true)
    public String inquiryIdBetween(Long brandUserId, Long creatorUserId) {
        return conversations.findFirstByOrderIdIsNullAndBrandUserIdAndCreatorUserId(brandUserId, creatorUserId).map(Conversation::getPublicId).orElse(null);
    }

    /** A message, for a report about it: its text and its conversation's id. */
    public record MessageFacts(String body, String conversationId) {}

    @Transactional(readOnly = true)
    public java.util.Optional<MessageFacts> message(String publicId) {
        return messages.findByPublicId(publicId)
                .flatMap(m -> conversations.findById(m.getConversationId()).map(c -> new MessageFacts(m.getBody(), c.getPublicId())));
    }

    // ---------- Helpers ----------

    private Conversation mine(AuthUser me, String id) {
        Conversation c = conversations.findByPublicId(id == null ? "" : id).orElse(null);
        if (c == null || (me.role() != Role.ADMIN && !me.userId().equals(c.getBrandUserId()) && !me.userId().equals(c.getCreatorUserId()))) {
            throw new ApiException(HttpStatus.NOT_FOUND, "No such conversation.", "CONVERSATION_NOT_FOUND");
        }
        return c;
    }

    /** FR-51: hidden until the order is completed; always hidden in inquiries. */
    private boolean contactsHidden(Conversation c, Map<Long, OrderFacts> facts) {
        if (c.inquiry()) return true;
        OrderFacts o = facts.get(c.getOrderId());
        return o == null || !o.completed();
    }

    private Map<Long, OrderFacts> factsOf(List<Conversation> list) {
        return orders.byIds(list.stream().map(Conversation::getOrderId).filter(x -> x != null).distinct().toList());
    }

    /** Names for message senders: the creator's display name, the brand's company, else the account name. */
    private final class Names {
        final Map<Long, CreatorProfile> creatorsById = new HashMap<>();
        final Map<Long, BrandInfo> brandsById = new HashMap<>();
        final Map<Long, User> usersById = new HashMap<>();

        Names(Set<Long> ids) {
            creatorsById.putAll(creators.profilesOfUsers(ids));
            brandsById.putAll(brands.infoOf(ids));
            usersById.putAll(users.getAll(ids));
        }

        String of(Long userId) {
            CreatorProfile p = creatorsById.get(userId);
            if (p != null) return p.getDisplayName();
            BrandInfo b = brandsById.get(userId);
            if (b != null && b.companyName() != null) return b.companyName();
            User u = usersById.get(userId);
            return u == null ? "Someone" : u.getName();
        }

        Party party(Long userId) {
            CreatorProfile p = creatorsById.get(userId);
            if (p != null) return new Party(p.getDisplayName(), p.getPhotoUrl(), p.getUsername());
            BrandInfo b = brandsById.get(userId);
            return new Party(of(userId), b == null ? null : b.logoUrl(), null);
        }
    }

    private static ChatMessage toMessage(Message m, String conversationId, Long viewerId, Names names) {
        Attachment a = m.getAttachmentUrl() == null ? null : new Attachment(m.getAttachmentUrl(), m.getAttachmentName(), m.getAttachmentType(), m.getAttachmentSizeBytes());
        return new ChatMessage(m.getPublicId(), conversationId, m.getSenderUserId().equals(viewerId), names.of(m.getSenderUserId()), m.getBody(), m.isMasked(), a,
                m.getCreatedAt(), m.getReadAt());
    }

    // ---------- Reading ----------

    /** GET /conversations: newest activity first; conversations without messages after the rest. Admins see all. */
    @Transactional(readOnly = true)
    public ConversationList list(AuthUser me) {
        List<Conversation> list;
        if (me.role() == Role.ADMIN) list = conversations.findAll();
        else {
            List<Long> orderIds = new ArrayList<>(orders.idsOf(me.userId()));
            if (orderIds.isEmpty()) orderIds.add(-1L);
            list = conversations.mine(me.userId(), orderIds);
        }
        Map<Long, OrderFacts> facts = factsOf(list);
        Map<Long, Long> unread = new HashMap<>();
        if (!list.isEmpty()) {
            for (Object[] row : messages.unreadCounts(list.stream().map(Conversation::getId).toList(), me.userId())) unread.put((Long) row[0], (Long) row[1]);
        }
        Set<Long> people = new HashSet<>();
        list.forEach(c -> {
            people.add(c.getBrandUserId());
            people.add(c.getCreatorUserId());
        });
        Names names = new Names(people);
        List<ConversationDto> out = new ArrayList<>();
        for (Conversation c : list) {
            Message last = messages.findFirstByConversationIdOrderByIdDesc(c.getId()).orElse(null);
            OrderFacts o = c.inquiry() ? null : facts.get(c.getOrderId());
            Long other = me.userId().equals(c.getBrandUserId()) ? c.getCreatorUserId() : c.getBrandUserId();
            out.add(new ConversationDto(c.getPublicId(), c.inquiry() ? "INQUIRY" : "ORDER", o == null ? null : o.publicId(), o == null ? "Before booking" : o.title(),
                    o == null ? null : o.status(), names.party(other), last == null ? null : toMessage(last, c.getPublicId(), me.userId(), names),
                    unread.getOrDefault(c.getId(), 0L), contactsHidden(c, facts), last == null ? c.getCreatedAt() : last.getCreatedAt()));
        }
        out.sort(Comparator.comparing((ConversationDto d) -> d.lastMessage() == null).thenComparing(Comparator.comparing(ConversationDto::updatedAt).reversed()));
        return new ConversationList(out, out.stream().mapToLong(ConversationDto::unreadCount).sum());
    }

    /** GET /conversations/{id}/messages, optionally only those after a message id. */
    @Transactional(readOnly = true)
    public MessageList messages(AuthUser me, String id, String after) {
        Conversation c = mine(me, id);
        List<Message> all;
        if (after != null && !after.isBlank()) {
            Long afterId = messages.findByPublicIdAndConversationId(after, c.getId()).map(Message::getId).orElse(0L);
            all = messages.findByConversationIdAndIdGreaterThanOrderByIdAsc(c.getId(), afterId);
        } else {
            all = messages.findByConversationIdOrderByIdAsc(c.getId());
        }
        Set<Long> people = new HashSet<>(Set.of(c.getBrandUserId(), c.getCreatorUserId()));
        Names names = new Names(people);
        return new MessageList(all.stream().map(m -> toMessage(m, c.getPublicId(), me.userId(), names)).toList(), contactsHidden(c, factsOf(List.of(c))), clock.instant());
    }

    // ---------- Writing ----------

    private Message store(Conversation c, Long senderId, String body, Attachment attachment) {
        boolean hidden = contactsHidden(c, factsOf(List.of(c)));
        ContactMask.Masked m = hidden ? ContactMask.mask(body) : new ContactMask.Masked(body, false);
        Instant now = clock.instant();
        Message row = new Message();
        row.setPublicId(Ulid.next(now.toEpochMilli()));
        row.setConversationId(c.getId());
        row.setSenderUserId(senderId);
        row.setBody(m.text());
        row.setMasked(m.masked());
        if (attachment != null) {
            row.setAttachmentUrl(attachment.url());
            row.setAttachmentName(attachment.name());
            row.setAttachmentType(attachment.contentType());
            row.setAttachmentSizeBytes(attachment.sizeBytes());
        }
        row.setCreatedAt(now);
        messages.save(row);
        // Live update for the other side (their view: mine = false).
        Long other = senderId.equals(c.getBrandUserId()) ? c.getCreatorUserId() : c.getBrandUserId();
        Names names = new Names(new HashSet<>(Set.of(c.getBrandUserId(), c.getCreatorUserId())));
        realtime.toUser(users.get(other).getPublicId(), RealtimePublisher.MESSAGES, toMessage(row, c.getPublicId(), other, names));
        return row;
    }

    /** Text, an attachment (image or PDF), or both. */
    static MessageInput validated(MessageInput in) {
        FieldCheck c = new FieldCheck();
        String body = in == null || in.body() == null ? "" : in.body().trim();
        if (body.length() > MAX_MESSAGE_LENGTH) c.fail("body", "Use at most " + MAX_MESSAGE_LENGTH + " characters.");
        Attachment a = in == null ? null : in.attachment();
        if (a != null) {
            if (a.url() == null || !Urls.isSafeImage(a.url())) c.fail("attachment.url", "Upload the file first.");
            c.text("attachment.name", a.name(), 1, 200, "Name the file.", "Use a shorter file name.");
            c.oneOf("attachment.contentType", a.contentType(), ATTACHMENT_TYPES, "Send an image or a PDF.");
            c.whole("attachment.sizeBytes", a.sizeBytes(), 1, 10L * 1024 * 1024, "Give the file size.", "That file is empty.", "Files can be at most 10 MB.");
        }
        if (body.isEmpty() && a == null) c.fail("body", "Write a message.");
        c.throwIfAny();
        return new MessageInput(body, a == null ? null : new Attachment(a.url(), a.name().trim(), a.contentType(), a.sizeBytes()));
    }

    @Transactional
    public ChatMessage send(AuthUser me, String id, MessageInput input) {
        Conversation c = mine(me, id);
        if (me.role() == Role.ADMIN) throw new ApiException(HttpStatus.FORBIDDEN, "Admins can read but not post in order chats.", "ROLE_NOT_ALLOWED");
        MessageInput body = validated(input);
        Message m = store(c, me.userId(), body.body(), body.attachment());
        return toMessage(m, c.getPublicId(), me.userId(), new Names(new HashSet<>(Set.of(c.getBrandUserId(), c.getCreatorUserId()))));
    }

    /** POST /conversations/{id}/read: everything the other side sent is now read. */
    @Transactional
    public void markRead(AuthUser me, String id) {
        Conversation c = mine(me, id);
        messages.markRead(c.getId(), me.userId(), clock.instant());
    }

    // ---------- Pre-booking inquiries (v3.0) ----------

    /** New inquiries the brand started in the last 30 days, against its plan's limit. */
    @Transactional(readOnly = true)
    public InquiryAllowance allowance(AuthUser me) {
        if (me.role() != Role.BRAND) throw new ApiException(HttpStatus.FORBIDDEN, "Only brands start inquiries.", "ROLE_NOT_ALLOWED");
        return allowanceOf(me.userId());
    }

    /** The brand's pre-booking inquiries in the rolling 30 days and its plan's limit (shown on the plan page). */
    @Transactional(readOnly = true)
    public InquiryAllowance inquiryAllowanceOf(Long brandUserId) {
        return allowanceOf(brandUserId);
    }

    private InquiryAllowance allowanceOf(Long brandUserId) {
        String plan = brands.infoOf(brandUserId).plan();
        Instant since = clock.instant().minus(Duration.ofDays(INQUIRY_WINDOW_DAYS));
        List<Conversation> counted = conversations.findByOrderIdIsNullAndBrandUserIdAndCreatedAtGreaterThanEqualOrderByCreatedAtAsc(brandUserId, since);
        Integer limit = FeeService.PLANS.stream().filter(p -> p.plan().equals(plan)).findFirst().map(FeeService.Plan::inquiryLimit).orElse(5);
        return new InquiryAllowance(plan, counted.size(), limit, counted.isEmpty() ? null : counted.get(0).getCreatedAt().plus(Duration.ofDays(INQUIRY_WINDOW_DAYS)));
    }

    /** POST /conversations/inquiries: the brand's first (or next) message to a creator before booking. */
    @Transactional
    public ConversationDto startInquiry(AuthUser me, InquiryInput in) {
        if (me.role() != Role.BRAND) throw new ApiException(HttpStatus.FORBIDDEN, "Only brands can message creators before booking.", "ROLE_NOT_ALLOWED");
        User brandUser = users.get(me.userId());
        if (!brandUser.isEmailVerified()) throw new ApiException(HttpStatus.FORBIDDEN, "Verify your email before messaging creators.", "EMAIL_NOT_VERIFIED");
        FieldCheck c = new FieldCheck();
        String username = c.text("creatorUsername", in.creatorUsername(), 1, 60, "Choose a creator.", "Choose a creator.");
        String body = c.text("body", in.body(), 10, MAX_MESSAGE_LENGTH, "Write at least 10 characters so the creator knows what you need.",
                "Use at most " + MAX_MESSAGE_LENGTH + " characters.");
        c.throwIfAny();
        CreatorProfile p = creators.approvedCreator(username);
        if (users.get(p.getUserId()).getStatus() != UserStatus.ACTIVE) throw new ApiException(HttpStatus.NOT_FOUND, "No creator with that username.", "CREATOR_NOT_FOUND");
        Conversation conv = conversations.findFirstByOrderIdIsNullAndBrandUserIdAndCreatorUserId(me.userId(), p.getUserId()).orElse(null);
        boolean isNew = conv == null;
        if (isNew) {
            InquiryAllowance a = allowanceOf(me.userId());
            if (a.limit() != null && a.used() >= a.limit()) {
                String planName = FeeService.PLANS.stream().filter(x -> x.plan().equals(a.plan())).findFirst().map(FeeService.Plan::name).orElse(a.plan());
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Your " + planName + " plan includes " + a.limit() + " new conversations every " + INQUIRY_WINDOW_DAYS
                        + " days. Upgrade your plan, or book the creator directly.", "INQUIRY_LIMIT");
            }
            conv = new Conversation();
            conv.setPublicId(Ulid.next(clock.instant().toEpochMilli()));
            conv.setBrandUserId(me.userId());
            conv.setCreatorUserId(p.getUserId());
            conv.setCreatedAt(clock.instant());
            conversations.save(conv);
        }
        store(conv, me.userId(), body, null);
        if (isNew) {
            String brand = brands.infoOf(me.userId()).companyName();
            notifications.deliver(p.getUserId(), "NEW_INQUIRY", (brand == null ? brandUser.getName() : brand) + " wants to talk before booking",
                    body.length() > 120 ? body.substring(0, 117) + "…" : body, "/messages/" + conv.getPublicId(), "ORDERS");
        }
        final String convId = conv.getPublicId();
        return list(me).content().stream().filter(x -> x.id().equals(convId)).findFirst().orElseThrow();
    }

    /** A message this person sent, for "download my data" (DPDP right of access). */
    public record SentMessage(String id, String conversationId, String body, boolean masked, String attachmentUrl, Instant createdAt) {}

    @Transactional(readOnly = true)
    public List<SentMessage> messagesSentBy(Long userId) {
        List<Message> mine = messages.findBySenderUserIdOrderByIdAsc(userId);
        Map<Long, String> convIds = new java.util.HashMap<>();
        conversations.findAllById(mine.stream().map(Message::getConversationId).distinct().toList()).forEach(c -> convIds.put(c.getId(), c.getPublicId()));
        return mine.stream().map(m -> new SentMessage(m.getPublicId(), convIds.get(m.getConversationId()), m.getBody(), m.isMasked(), m.getAttachmentUrl(), m.getCreatedAt()))
                .toList();
    }
}
