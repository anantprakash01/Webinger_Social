package com.webinger.collab.order.service;

import com.webinger.collab.common.Ulid;
import com.webinger.collab.common.web.ApiException;
import com.webinger.collab.common.web.FieldCheck;
import com.webinger.collab.order.domain.Delivery;
import com.webinger.collab.order.domain.Order;
import com.webinger.collab.order.domain.OrderBrief;
import com.webinger.collab.order.domain.OrderDraft;
import com.webinger.collab.order.domain.OrderEvent;
import com.webinger.collab.order.domain.OrderExtension;
import com.webinger.collab.order.domain.OrderShipment;
import com.webinger.collab.order.repository.DeliveryRepository;
import com.webinger.collab.order.repository.OrderBriefRepository;
import com.webinger.collab.order.repository.OrderDraftRepository;
import com.webinger.collab.order.repository.OrderEventRepository;
import com.webinger.collab.order.repository.OrderExtensionRepository;
import com.webinger.collab.order.repository.OrderShipmentRepository;
import com.webinger.collab.order.service.OrderInputs.DeliverRequest;
import com.webinger.collab.order.service.OrderStateMachine.Status;
import com.webinger.collab.order.web.OrderDtos.Detail;
import com.webinger.collab.security.AuthUser;
import com.webinger.collab.user.domain.Role;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The collaboration around an order (launch-readiness phase C), ported from the mock's handlers/collab.ts: drafts
 * shared for approval before posting, product shipping, requests for more time and manual post results. None of
 * these change the order status or move money (the state machine stays the only path for that); each adds a
 * timeline event and notifies the other side (FR-52). Every call answers with the order as the caller sees it.
 */
@Service
public class OrderCollabService {
    public static final int MAX_EXTENSION_DAYS = 14;

    private final OrderService orders;
    private final OrderDraftRepository drafts;
    private final OrderShipmentRepository shipments;
    private final OrderExtensionRepository extensions;
    private final OrderBriefRepository briefs;
    private final DeliveryRepository deliveries;
    private final OrderEventRepository events;
    private final Clock clock;

    public OrderCollabService(OrderService orders, OrderDraftRepository drafts, OrderShipmentRepository shipments, OrderExtensionRepository extensions,
            OrderBriefRepository briefs, DeliveryRepository deliveries, OrderEventRepository events, Clock clock) {
        this.orders = orders;
        this.drafts = drafts;
        this.shipments = shipments;
        this.extensions = extensions;
        this.briefs = briefs;
        this.deliveries = deliveries;
        this.events = events;
        this.clock = clock;
    }

    public record DraftReview(String decision, String note) {}

    public record ShipmentInput(String courier, String trackingNumber) {}

    public record ExtensionRequest(Integer extraDays, String reason) {}

    public record ExtensionReview(String decision) {}

    public record MetricsInput(Integer itemIndex, Long views, Long likes, Long comments, Long shares, Long reach) {}

    private static void as(AuthUser me, Role role, String what) {
        if (me.role() != role) throw new ApiException(HttpStatus.FORBIDDEN, "Only the " + (role == Role.BRAND ? "brand" : "creator") + " can " + what + ".", "ROLE_NOT_ALLOWED");
    }

    private static void inState(Order o, Set<Status> states, String detail) {
        if (!states.contains(o.getStatus())) throw new ApiException(HttpStatus.CONFLICT, detail, "INVALID_TRANSITION");
    }

    /** A timeline event that does not change the status, plus its notification. */
    private void record(Order o, AuthUser me, String type, String note) {
        events.save(new OrderEvent(o.getId(), type, o.getStatus().name(), o.getStatus().name(), me.userId(), note, clock.instant()));
        orders.publish(o, type, me.userId(), note);
    }

    // ---------- Drafts ----------

    @Transactional
    public Detail shareDraft(AuthUser me, String id, DeliverRequest input) {
        Order o = orders.visibleOrder(me, id);
        as(me, Role.CREATOR, "share a draft");
        inState(o, Set.of(Status.IN_PROGRESS), "Drafts can be shared while the order is in progress.");
        if (drafts.existsByOrderIdAndStatus(o.getId(), "PENDING")) throw new ApiException(HttpStatus.CONFLICT, "The brand is still reviewing your last draft.", "DRAFT_PENDING");
        DeliverRequest body = input.validated();
        Instant now = clock.instant();
        OrderDraft d = new OrderDraft();
        d.setPublicId(Ulid.next(now.toEpochMilli()));
        d.setOrderId(o.getId());
        d.setItems(new ArrayList<>(body.items().stream().map(i -> new OrderDraft.DraftItem(i.type(), i.url(), i.name())).toList()));
        d.setNote(body.note());
        d.setStatus("PENDING");
        d.setSubmittedAt(now);
        drafts.save(d);
        record(o, me, "DRAFT_SHARED", body.note());
        return orders.detail(me, o.getPublicId());
    }

    @Transactional
    public Detail reviewDraft(AuthUser me, String id, String draftId, DraftReview in) {
        Order o = orders.visibleOrder(me, id);
        as(me, Role.BRAND, "review drafts");
        OrderDraft d = drafts.findByPublicIdAndOrderId(draftId == null ? "" : draftId, o.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No such draft.", "NOT_FOUND"));
        if (!"PENDING".equals(d.getStatus())) throw new ApiException(HttpStatus.CONFLICT, "This draft has already been reviewed.", "DRAFT_REVIEWED");
        inState(o, Set.of(Status.IN_PROGRESS), "Drafts can be reviewed while the order is in progress.");
        FieldCheck c = new FieldCheck();
        c.oneOf("decision", in.decision(), Set.of("APPROVE", "CHANGES"), "Approve or ask for changes.");
        String note = c.optionalText("note", in.note(), 2000, "Use at most 2000 characters.");
        if ("CHANGES".equals(in.decision()) && (note == null || note.length() < 10)) c.fail("note", "Explain the changes in at least 10 characters.");
        c.throwIfAny();
        boolean approve = "APPROVE".equals(in.decision());
        d.setStatus(approve ? "APPROVED" : "CHANGES_REQUESTED");
        d.setFeedback(note == null || note.isEmpty() ? null : note);
        d.setReviewedAt(clock.instant());
        record(o, me, approve ? "DRAFT_APPROVED" : "DRAFT_CHANGES_REQUESTED", d.getFeedback());
        return orders.detail(me, o.getPublicId());
    }

    // ---------- Product shipping ----------

    @Transactional
    public Detail saveShipment(AuthUser me, String id, ShipmentInput in) {
        Order o = orders.visibleOrder(me, id);
        as(me, Role.BRAND, "add shipping");
        if (!briefs.findById(o.getId()).map(OrderBrief::isNeedsShipping).orElse(false))
            throw new ApiException(HttpStatus.CONFLICT, "This order does not need a product shipped.", "NO_SHIPPING");
        inState(o, Set.of(Status.PENDING_ACCEPTANCE, Status.IN_PROGRESS), "Shipping can be added before delivery.");
        FieldCheck c = new FieldCheck();
        String courier = c.text("courier", in.courier(), 2, 60, "Name the courier.", "Use at most 60 characters.");
        String tracking = c.text("trackingNumber", in.trackingNumber(), 4, 40, "Enter the tracking number.", "Use at most 40 characters.");
        if (tracking != null && !tracking.matches("^[A-Za-z0-9-]+$")) c.fail("trackingNumber", "Letters, digits and dashes only.");
        c.throwIfAny();
        OrderShipment s = shipments.findById(o.getId()).orElse(null);
        if (s != null && s.getReceivedAt() != null) throw new ApiException(HttpStatus.CONFLICT, "The creator already received the product.", "ALREADY_RECEIVED");
        if (s == null) {
            s = new OrderShipment();
            s.setOrderId(o.getId());
        }
        s.setCourier(courier);
        s.setTrackingNumber(tracking);
        s.setShippedAt(clock.instant());
        shipments.save(s);
        record(o, me, "SHIPPED", courier + " " + tracking);
        return orders.detail(me, o.getPublicId());
    }

    @Transactional
    public Detail markReceived(AuthUser me, String id) {
        Order o = orders.visibleOrder(me, id);
        as(me, Role.CREATOR, "confirm receipt");
        OrderShipment s = shipments.findById(o.getId()).orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "Nothing has been shipped yet.", "NOT_SHIPPED"));
        if (s.getReceivedAt() != null) throw new ApiException(HttpStatus.CONFLICT, "Already marked as received.", "ALREADY_RECEIVED");
        inState(o, Set.of(Status.PENDING_ACCEPTANCE, Status.IN_PROGRESS), "Receipt can be confirmed before delivery.");
        s.setReceivedAt(clock.instant());
        record(o, me, "RECEIVED", null);
        return orders.detail(me, o.getPublicId());
    }

    // ---------- More time ----------

    @Transactional
    public Detail requestExtension(AuthUser me, String id, ExtensionRequest in) {
        Order o = orders.visibleOrder(me, id);
        as(me, Role.CREATOR, "ask for more time");
        inState(o, Set.of(Status.IN_PROGRESS), "More time can be requested while the order is in progress.");
        if (extensions.findFirstByOrderIdAndStatus(o.getId(), "PENDING").isPresent())
            throw new ApiException(HttpStatus.CONFLICT, "You already asked for more time; wait for the brand.", "EXTENSION_PENDING");
        FieldCheck c = new FieldCheck();
        c.whole("extraDays", in.extraDays(), 1, MAX_EXTENSION_DAYS, "Enter the number of days.", "1 to 14 days.", "1 to 14 days.");
        String reason = c.text("reason", in.reason(), 10, 500, "Explain in at least 10 characters.", "Use at most 500 characters.");
        c.throwIfAny();
        Instant now = clock.instant();
        Instant base = o.getDueAt() != null ? o.getDueAt() : now;
        OrderExtension x = new OrderExtension();
        x.setOrderId(o.getId());
        x.setExtraDays(in.extraDays());
        x.setReason(reason);
        x.setStatus("PENDING");
        x.setRequestedAt(now);
        x.setNewDueAt(base.plus(Duration.ofDays(in.extraDays())));
        extensions.save(x);
        record(o, me, "EXTENSION_REQUESTED", in.extraDays() + " more day" + (in.extraDays() == 1 ? "" : "s") + " — " + reason);
        return orders.detail(me, o.getPublicId());
    }

    @Transactional
    public Detail reviewExtension(AuthUser me, String id, ExtensionReview in) {
        Order o = orders.visibleOrder(me, id);
        as(me, Role.BRAND, "answer a request for more time");
        OrderExtension x = extensions.findFirstByOrderIdAndStatus(o.getId(), "PENDING")
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "There is no pending request for more time.", "NO_PENDING_EXTENSION"));
        inState(o, Set.of(Status.IN_PROGRESS), "The order is no longer in progress.");
        String decision = in == null ? null : in.decision();
        if (!"ACCEPT".equals(decision) && !"DECLINE".equals(decision)) throw FieldCheck.invalid("decision", "Accept or decline.");
        x.setStatus("ACCEPT".equals(decision) ? "ACCEPTED" : "DECLINED");
        x.setDecidedAt(clock.instant());
        if ("ACCEPT".equals(decision)) {
            // The one change to a deadline outside the state machine: agreed by both sides, no money involved.
            o.setDueAt(x.getNewDueAt());
            o.setUpdatedAt(clock.instant());
        }
        record(o, me, "ACCEPT".equals(decision) ? "EXTENSION_ACCEPTED" : "EXTENSION_DECLINED", null);
        return orders.detail(me, o.getPublicId());
    }

    // ---------- Post results ----------

    @Transactional
    public Detail saveMetrics(AuthUser me, String id, String deliveryId, MetricsInput in) {
        Order o = orders.visibleOrder(me, id);
        as(me, Role.CREATOR, "add post results");
        inState(o, Set.of(Status.DELIVERED, Status.COMPLETED), "Results can be added once the post is delivered.");
        Delivery d = deliveries.findByOrderIdOrderByIdDesc(o.getId()).stream().filter(x -> x.getPublicId().equals(deliveryId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No such delivery.", "NOT_FOUND"));
        long max = 10_000_000_000L;
        FieldCheck c = new FieldCheck();
        c.whole("itemIndex", in.itemIndex(), 0, 100, "Choose a post.", "Choose a post.", "Choose a post.");
        c.whole("views", in.views(), 0, max, "Enter a number.", "Cannot be negative.", "That number is too large.");
        c.whole("likes", in.likes(), 0, max, "Enter a number.", "Cannot be negative.", "That number is too large.");
        c.whole("comments", in.comments(), 0, max, "Enter a number.", "Cannot be negative.", "That number is too large.");
        if (in.shares() != null) c.whole("shares", in.shares(), 0, max, "Enter a number.", "Cannot be negative.", "That number is too large.");
        if (in.reach() != null) c.whole("reach", in.reach(), 0, max, "Enter a number.", "Cannot be negative.", "That number is too large.");
        c.throwIfAny();
        Delivery.Item item = in.itemIndex() < d.getItems().size() ? d.getItems().get(in.itemIndex()) : null;
        if (item == null || !"POST_URL".equals(item.getType())) {
            throw ApiException.field(HttpStatus.UNPROCESSABLE_CONTENT, "Results can only be added to a post link.", "VALIDATION_FAILED", "itemIndex", "Not a post link.");
        }
        boolean first = item.getMetricsRecordedAt() == null;
        item.setViews(in.views());
        item.setLikes(in.likes());
        item.setComments(in.comments());
        item.setShares(in.shares());
        item.setReach(in.reach());
        item.setMetricsRecordedAt(clock.instant());
        deliveries.save(d);
        if (first) record(o, me, "METRICS_ADDED", null);
        return orders.detail(me, o.getPublicId());
    }
}
