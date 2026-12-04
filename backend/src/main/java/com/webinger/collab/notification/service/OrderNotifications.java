package com.webinger.collab.notification.service;

import com.webinger.collab.common.Rupees;
import com.webinger.collab.order.service.OrderChanged;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * FR-52: an in-app notification (and email, per preferences) for every order event, to each participant who did not
 * cause it; system events (expiry, auto-approval) go to both sides. The same wording as the mock's notify.ts.
 * Runs in the order's transaction, so a notification exists exactly when its order change does.
 */
@Component
public class OrderNotifications {
    private final NotificationService notifications;

    public OrderNotifications(NotificationService notifications) {
        this.notifications = notifications;
    }

    record Draft(Long userId, String title, String body, String link) {}

    private static String first(String name) {
        return name.split(" ")[0];
    }

    /** The notifications for one order event, before dropping the one to whoever caused it. */
    static List<Draft> drafts(OrderChanged e) {
        String payout = Rupees.format(e.creatorPayoutCents());
        String total = Rupees.format(e.totalCents());
        String t = e.title();
        String brandLink = "/brand/orders/" + e.orderId();
        String creatorLink = "/creator/orders/" + e.orderId();
        List<Draft> out = new ArrayList<>();
        java.util.function.BiConsumer<String, String> toBrand = (title, body) -> out.add(new Draft(e.brandUserId(), title, body, brandLink));
        java.util.function.BiConsumer<String, String> toCreator = (title, body) -> out.add(new Draft(e.creatorUserId(), title, body, creatorLink));
        String creator = first(e.creatorName());
        boolean byBrand = e.brandUserId().equals(e.actorId());
        switch (e.type()) {
            case "CREATE" -> toCreator.accept("New order from " + e.brandName(), "“" + t + "” — you receive " + payout + ". Accept within 72 hours.");
            case "ACCEPT" -> toBrand.accept(creator + " accepted your order", "“" + t + "” is in progress. " + total + " was charged and is held in escrow.");
            case "DECLINE" -> toBrand.accept(creator + " declined your order", "“" + t + "” — the card hold was released and you were not charged.");
            case "CANCEL" -> {
                if (byBrand) toCreator.accept(e.brandName() + " cancelled an order", "“" + t + "” was cancelled before you accepted it.");
                else toBrand.accept(creator + " cancelled your order", "“" + t + "” — the card hold was released and you were not charged.");
            }
            case "EXPIRE" -> {
                toBrand.accept("Order expired", creator + " didn't accept “" + t + "” within 72 hours. The card hold was released.");
                toCreator.accept("Order expired", "You didn't accept “" + t + "” within 72 hours, so it was closed.");
            }
            case "DELIVER" -> toBrand.accept(creator + " delivered “" + t + "”", "Review it within 72 hours: approve, ask for a revision, or open a dispute.");
            case "REQUEST_REVISION" -> toCreator.accept("Revision requested",
                    e.brandName() + " asked for changes to “" + t + "”" + (e.note() != null ? ": “" + e.note() + "”" : "."));
            case "APPROVE" -> toCreator.accept(e.brandName() + " approved your work", "“" + t + "” is complete. " + payout + " was added to your balance.");
            case "AUTO_APPROVE" -> {
                toBrand.accept("Delivery approved automatically", "“" + t + "” was approved after 72 hours without a review.");
                toCreator.accept("Approved automatically", "“" + t + "” is complete. " + payout + " was added to your balance.");
            }
            case "DISPUTE" -> toCreator.accept("A dispute was opened", e.brandName() + " disputed “" + t + "”. Our team will review it; the money stays in escrow.");
            case "ADMIN_RELEASE" -> {
                toBrand.accept("Dispute resolved", "“" + t + "”: the payment was released to the creator.");
                toCreator.accept("Dispute resolved in your favour", payout + " was added to your balance.");
            }
            case "ADMIN_REFUND" -> {
                String refund = Rupees.format(e.refundedCents());
                toBrand.accept("Dispute resolved — refund", refund + " was refunded for “" + t + "”.");
                toCreator.accept("Dispute resolved", refund + " was refunded to the brand for “" + t + "”.");
            }
            case "DRAFT_SHARED" -> toBrand.accept(creator + " shared a draft", "Approve the draft for “" + t + "” or ask for changes before it's posted.");
            case "DRAFT_APPROVED" -> toCreator.accept("Draft approved", e.brandName() + " approved your draft for “" + t + "”. Go ahead and post it, then deliver.");
            case "DRAFT_CHANGES_REQUESTED" -> toCreator.accept("Changes requested on your draft",
                    e.brandName() + (e.note() != null ? ": “" + e.note() + "”" : " asked for changes to “" + t + "”."));
            case "SHIPPED" -> toCreator.accept("Product shipped to you", e.brandName() + " shipped the product for “" + t + "”" + (e.note() != null ? " — " + e.note() : "") + ".");
            case "RECEIVED" -> toBrand.accept("Product received", creator + " received the product for “" + t + "”.");
            case "EXTENSION_REQUESTED" -> toBrand.accept(creator + " asked for more time", "“" + t + "”" + (e.note() != null ? ": " + e.note() : "") + ". Accept or decline on the order page.");
            case "EXTENSION_ACCEPTED" -> toCreator.accept("More time granted", e.brandName() + " moved the due date of “" + t + "”.");
            case "EXTENSION_DECLINED" -> toCreator.accept("Request for more time declined", "The due date of “" + t + "” stays the same.");
            case "METRICS_ADDED" -> toBrand.accept("Post results added", creator + " added views and engagement for “" + t + "”.");
            // v3.1: the creator's answer to a dispute, to the brand (type DISPUTE_UPDATE).
            case "DISPUTE_RESPONSE" -> toBrand.accept(e.creatorName() + " responded to your dispute",
                    e.note() == null ? "" : e.note().length() > 120 ? e.note().substring(0, 117) + "…" : e.note());
            case "ADMIN_CANCEL" -> {
                String refund = Rupees.format(e.refundedCents());
                toBrand.accept("Order cancelled by our team", "“" + t + "” was cancelled and " + refund + " refunded to your payment method.");
                toCreator.accept("Order cancelled by our team", "“" + t + "” was cancelled by our team and the brand was refunded.");
            }
            default -> {}
        }
        return out;
    }

    @EventListener
    public void on(OrderChanged e) {
        for (Draft d : drafts(e)) {
            if (d.userId().equals(e.actorId())) continue;
            notifications.deliver(d.userId(), "DISPUTE_RESPONSE".equals(e.type()) ? "DISPUTE_UPDATE" : "ORDER_EVENT", d.title(), d.body(), d.link(), "ORDERS");
        }
    }
}
