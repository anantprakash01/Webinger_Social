package com.webinger.collab.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.webinger.collab.chat.service.ContactMask;
import com.webinger.collab.messaging.OutboxMessage;
import com.webinger.collab.messaging.OutboxMessageRepository;
import com.webinger.collab.support.ApiTest;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Chat (FR-50, FR-51), pre-booking inquiries (v3.0), notifications (FR-52) and preferences (FR-53), ported from
 * frontend/src/api/mock/handlers/engagement.test.ts, inquiries.test.ts and retention.test.ts.
 */
class ChatApiTest extends ApiTest {
    static final String BRIEF = "{\"requirements\":\"A short Reel with the tote bag, natural light.\",\"needsShipping\":false}";
    static final AtomicInteger KEYS = new AtomicInteger();

    @Autowired
    OutboxMessageRepository outbox;

    static String key() {
        return "chat-key-" + KEYS.incrementAndGet();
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
        login("brand@demo.test", DEMO_PASSWORD);
    }

    void asLeo() throws Exception {
        login("creator@demo.test", DEMO_PASSWORD);
    }

    /** Saltbay orders Leo's cheapest package (paid in the simulated Checkout); returns the order id. */
    String placeOrder() throws Exception {
        asBrand();
        String pkg = call("GET", "/creators/leomakes", null).str("$.packages[0].id");
        long total = num(call("GET", "/orders/quote?packageId=" + pkg, null).get("$.totalCents"));
        String session = call("POST", "/payments/sessions", "{\"purpose\":\"ORDER\",\"amountCents\":" + total + "}").str("$.id");
        Res paid = call("POST", "/dev/razorpay/pay", "{\"sessionId\":\"" + session + "\",\"method\":\"UPI\",\"vpa\":\"success@razorpay\"}");
        String proof = "{\"sessionId\":\"" + session + "\",\"razorpayPaymentId\":\"" + paid.str("$.razorpayPaymentId") + "\",\"razorpaySignature\":\"" + paid.str("$.razorpaySignature")
                + "\"}";
        return expect(call("POST", "/orders", "{\"packageId\":\"" + pkg + "\",\"brief\":" + BRIEF + ",\"payment\":" + proof + "}", key()), 201, null).str("$.orderId");
    }

    String send(String conv, String text) throws Exception {
        return "{\"body\":\"" + text + "\"}";
    }

    @Nested
    class Chat {
        @Test
        void oneConversationPerOrderVisibleOnlyToItsParticipants() throws Exception {
            asLeo();
            Res list = expect(call("GET", "/conversations", null), 200, null);
            long orders = num(call("GET", "/orders?size=50", null).get("$.totalElements"));
            assertThat(list(list, "$.content[?(@.kind == 'ORDER')]")).hasSize((int) orders);
            assertThat(num(list.get("$.unreadTotal"))).isPositive();
            assertThat(list.str("$.content[0].counterparty.name")).isEqualTo("Saltbay Supply Co.");
            String conv = list.str("$.content[0].id");
            login("meeracooks@creators.demo.test", DEMO_PASSWORD); // a creator with no orders
            expect(call("GET", "/conversations/" + conv + "/messages", null), 404, "CONVERSATION_NOT_FOUND");
            assertThat(list(call("GET", "/conversations", null), "$.content")).isEmpty();
        }

        @Test
        void masksContactDetailsBeforeCompletionAndStopsAfter() throws Exception {
            String orderId = placeOrder();
            String conv = call("GET", "/orders/" + orderId, null).str("$.conversationId");
            assertThat(conv).hasSize(26);
            Res sent = expect(call("POST", "/conversations/" + conv + "/messages", "{\"body\":\"Email maya@saltbay.example.com or call 415 555 0101\"}"), 201, null);
            assertThat(sent.str("$.body")).isEqualTo("Email [email hidden] or call [phone hidden]");
            assertThat((Boolean) sent.get("$.masked")).isTrue();
            assertThat((Boolean) sent.get("$.mine")).isTrue();
            assertThat((Boolean) call("GET", "/conversations/" + conv + "/messages", null).get("$.contactsHidden")).isTrue();
            expect(call("POST", "/conversations/" + conv + "/messages", "{\"body\":\"   \"}"), 422, "VALIDATION_FAILED");

            asLeo();
            call("POST", "/orders/" + orderId + "/accept", null, key());
            call("POST", "/orders/" + orderId + "/deliver", "{\"items\":[{\"type\":\"POST_URL\",\"url\":\"https://example.com/p/9\"}]}", key());
            asBrand();
            call("POST", "/orders/" + orderId + "/approve", null, key());
            Res after = expect(call("POST", "/conversations/" + conv + "/messages", "{\"body\":\"Thanks! For future work: maya@saltbay.example.com\"}"), 201, null);
            assertThat((Boolean) after.get("$.masked")).isFalse();
            assertThat(after.str("$.body")).isEqualTo("Thanks! For future work: maya@saltbay.example.com");
        }

        @Test
        void tracksUnreadMessagesAndMarksThemRead() throws Exception {
            asLeo();
            Res list = call("GET", "/conversations", null);
            String withUnread = list(list, "$.content[?(@.unreadCount > 0)].id").getFirst().toString();
            expect(call("POST", "/conversations/" + withUnread + "/read", null), 204, null);
            assertThat(list(call("GET", "/conversations", null), "$.content[?(@.id == '" + withUnread + "')].unreadCount")).containsExactly(0);
            // The sender sees when it was read.
            asBrand();
            Res msgs = call("GET", "/conversations/" + withUnread + "/messages", null);
            assertThat((Object) msgs.get("$.messages[-1].readAt")).isNotNull();
        }

        @Test
        void theSeededChatHidesTheCreatorsPhoneNumber() throws Exception {
            asLeo();
            String conv = list(call("GET", "/conversations", null), "$.content[?(@.lastMessage != null)].id").getFirst().toString();
            Res msgs = call("GET", "/conversations/" + conv + "/messages", null);
            assertThat(list(msgs, "$.messages[*].body")).anyMatch(b -> b.toString().contains("[phone hidden]"));
            assertThat(list(msgs, "$.messages[*].senderName")).contains("Saltbay Supply Co.", "Leo Fernandes");
            // Only newer messages after a given one.
            String firstId = msgs.str("$.messages[0].id");
            assertThat(list(call("GET", "/conversations/" + conv + "/messages?after=" + firstId, null), "$.messages")).hasSize(2);
        }

        @Test
        void sendsAnAttachmentAndAdminsMayReadButNotPost() throws Exception {
            asLeo();
            String conv = call("GET", "/conversations", null).str("$.content[0].id");
            Res a = expect(call("POST", "/conversations/" + conv + "/messages",
                    "{\"body\":\"\",\"attachment\":{\"url\":\"/api/v1/files/message_attachment/x/brief.pdf\",\"name\":\"brief.pdf\",\"contentType\":\"application/pdf\",\"sizeBytes\":1200}}"),
                    201, null);
            assertThat(a.str("$.attachment.name")).isEqualTo("brief.pdf");
            expect(call("POST", "/conversations/" + conv + "/messages", "{\"attachment\":{\"url\":\"javascript:x\",\"name\":\"x\",\"contentType\":\"text/html\",\"sizeBytes\":1}}"),
                    422, "VALIDATION_FAILED");
            login("admin@demo.test", DEMO_PASSWORD);
            expect(call("GET", "/conversations/" + conv + "/messages", null), 200, null);
            expect(call("POST", "/conversations/" + conv + "/messages", "{\"body\":\"Hello from admin\"}"), 403, "ROLE_NOT_ALLOWED");
        }
    }

    @Nested
    class Inquiries {
        @Test
        void opensAnInquiryReusesItMasksContactsAndShowsOnBothSides() throws Exception {
            asBrand();
            Res c = expect(call("POST", "/conversations/inquiries",
                    "{\"creatorUsername\":\"leomakes\",\"body\":\"Hi Leo, are you free in July? Mail me at maya@saltbay.in or call 98765 43210.\"}"), 201, null);
            assertThat(c.str("$.kind")).isEqualTo("INQUIRY");
            assertThat((Object) c.get("$.orderId")).isNull();
            assertThat((Object) c.get("$.orderStatus")).isNull();
            assertThat((Boolean) c.get("$.contactsHidden")).isTrue();
            assertThat(c.str("$.orderTitle")).isEqualTo("Before booking");
            String id = c.str("$.id");
            Res msgs = call("GET", "/conversations/" + id + "/messages", null);
            assertThat(msgs.str("$.messages[0].body")).contains("[email hidden]", "[phone hidden]");

            Res again = expect(call("POST", "/conversations/inquiries", "{\"creatorUsername\":\"leomakes\",\"body\":\"One more question about usage rights.\"}"), 201, null);
            assertThat(again.str("$.id")).isEqualTo(id);
            assertThat(call("GET", "/creators/leomakes", null).str("$.myInquiryId")).isEqualTo(id);

            asLeo();
            Res mine = call("GET", "/conversations", null);
            assertThat(list(mine, "$.content[?(@.id == '" + id + "')].counterparty.name")).containsExactly("Saltbay Supply Co.");
            assertThat(list(mine, "$.content[?(@.id == '" + id + "')].unreadCount")).containsExactly(2);
            call("POST", "/conversations/" + id + "/messages", "{\"body\":\"Yes! Reach me on 9876543210\"}");
            assertThat(call("GET", "/conversations/" + id + "/messages", null).str("$.messages[-1].body")).contains("[phone hidden]");
            assertThat(list(call("GET", "/notifications", null), "$.content[?(@.type == 'NEW_INQUIRY')].link")).contains("/messages/" + id);
            // Leo sees no inquiry id on his own profile.
            assertThat((Object) call("GET", "/creators/leomakes", null).get("$.myInquiryId")).isNull();
        }

        @Test
        void isBrandOnlyNeedsAVerifiedEmailAndAnApprovedCreator() throws Exception {
            asLeo();
            expect(call("POST", "/conversations/inquiries", "{\"creatorUsername\":\"leomakes\",\"body\":\"Hello there, testing.\"}"), 403, "ROLE_NOT_ALLOWED");
            login("unverified@demo.test", DEMO_PASSWORD);
            expect(call("POST", "/conversations/inquiries", "{\"creatorUsername\":\"leomakes\",\"body\":\"Hello there, testing.\"}"), 403, "EMAIL_NOT_VERIFIED");
            asBrand();
            expect(call("POST", "/conversations/inquiries", "{\"creatorUsername\":\"tarasings\",\"body\":\"Hello there, testing.\"}"), 404, "CREATOR_NOT_FOUND");
            expect(call("POST", "/conversations/inquiries", "{\"creatorUsername\":\"leomakes\",\"body\":\"Hi\"}"), 422, "VALIDATION_FAILED");
        }

        @Test
        void limitsNewInquiriesPer30DaysByPlanAndOtherBrandsCannotReadThem() throws Exception {
            asBrand();
            Res before = call("GET", "/conversations/inquiries/allowance", null);
            assertThat(before.str("$.plan")).isEqualTo("FREE");
            assertThat(num(before.get("$.limit"))).isEqualTo(5);
            List<String> creators = List.of("anayabeauty", "kabirfits", "meeracooks", "rohantech", "priyatravels", "arjunlaughs");
            for (int i = 0; i < 5; i++) {
                expect(call("POST", "/conversations/inquiries", "{\"creatorUsername\":\"" + creators.get(i) + "\",\"body\":\"Are you taking work next month?\"}"), 201, null);
            }
            Res full = call("GET", "/conversations/inquiries/allowance", null);
            assertThat(num(full.get("$.used"))).isEqualTo(5);
            assertThat(full.str("$.resetsAt")).isNotNull();
            Res limited = expect(call("POST", "/conversations/inquiries", "{\"creatorUsername\":\"arjunlaughs\",\"body\":\"Are you taking work next month?\"}"), 429, "INQUIRY_LIMIT");
            assertThat(limited.str("$.detail")).startsWith("Your Free plan includes 5 new conversations every 30 days.");
            // Writing in an existing inquiry is not limited.
            String existing = expect(call("POST", "/conversations/inquiries", "{\"creatorUsername\":\"anayabeauty\",\"body\":\"Following up on my question.\"}"), 201, null).str("$.id");

            clock.advance(java.time.Duration.ofDays(31));
            asBrand();
            assertThat(num(call("GET", "/conversations/inquiries/allowance", null).get("$.used"))).isZero();

            login("unverified@demo.test", DEMO_PASSWORD);
            expect(call("GET", "/conversations/" + existing + "/messages", null), 404, "CONVERSATION_NOT_FOUND");
            asLeo();
            expect(call("GET", "/conversations/inquiries/allowance", null), 403, "ROLE_NOT_ALLOWED");
        }
    }

    @Nested
    class Notifications {
        @Test
        void everyOrderChangeNotifiesTheOtherSideAndEmailsThem() throws Exception {
            String orderId = placeOrder();
            asLeo();
            Res leoN = call("GET", "/notifications", null);
            assertThat(leoN.str("$.content[0].type")).isEqualTo("ORDER_EVENT");
            assertThat(leoN.str("$.content[0].title")).isEqualTo("New order from Saltbay Supply Co.");
            assertThat(leoN.str("$.content[0].body")).isEqualTo("“3 Instagram Stories” — you receive ₹4,932.00. Accept within 72 hours.");
            assertThat((Boolean) leoN.get("$.content[0].read")).isFalse();
            assertThat(leoN.str("$.content[0].link")).isEqualTo("/creator/orders/" + orderId);
            call("POST", "/orders/" + orderId + "/accept", null, key());
            asBrand();
            Res brandN = call("GET", "/notifications", null);
            assertThat(brandN.str("$.content[0].title")).isEqualTo("Leo accepted your order");
            assertThat(brandN.str("$.content[0].link")).isEqualTo("/brand/orders/" + orderId);
            // The actor is not told about their own action.
            asLeo();
            assertThat(list(call("GET", "/notifications?size=50", null), "$.content[?(@.link == '/creator/orders/" + orderId + "')]")).hasSize(1);
            // FR-52 email.
            List<OutboxMessage> mails = outbox.findTop50ByToAddressOrderByIdDesc("brand@demo.test");
            assertThat(mails.getFirst().getSubject()).isEqualTo("Leo accepted your order");
            assertThat(mails.getFirst().getChannel()).isEqualTo("EMAIL");
        }

        @Test
        void systemEventsNotifyBothSides() throws Exception {
            String orderId = placeOrder();
            call("POST", "/dev/simulate-time", "{\"hours\":73}");
            asBrand();
            assertThat(list(call("GET", "/notifications?size=50", null), "$.content[?(@.link == '/brand/orders/" + orderId + "')].title")).contains("Order expired");
            asLeo();
            assertThat(list(call("GET", "/notifications?size=50", null), "$.content[?(@.link == '/creator/orders/" + orderId + "')].title")).contains("Order expired");
        }

        @Test
        void countsUnreadAndMarksReadByIdOrAll() throws Exception {
            placeOrder();
            asLeo();
            Res before = call("GET", "/notifications", null);
            long unread = num(before.get("$.unreadCount"));
            assertThat(unread).isPositive();
            String first = list(before, "$.content[?(@.read == false)].id").getFirst().toString();
            expect(call("POST", "/notifications/read", "{\"ids\":[\"" + first + "\"]}"), 204, null);
            assertThat(num(call("GET", "/notifications", null).get("$.unreadCount"))).isEqualTo(unread - 1);
            expect(call("POST", "/notifications/read", "{\"all\":true}"), 204, null);
            assertThat(num(call("GET", "/notifications?unreadOnly=true", null).get("$.totalElements"))).isZero();
            expect(call("POST", "/notifications/read", "{}"), 422, "VALIDATION_FAILED");
        }

        @Test
        void vettingAndPayoutsNotifyTheCreator() throws Exception {
            login("admin@demo.test", DEMO_PASSWORD);
            String id = ((List<?>) call("GET", "/admin/vetting", null).get("$.content[?(@.username == 'tarasings')].creatorId")).getFirst().toString();
            call("POST", "/admin/creators/" + id + "/approve", null);
            login("tarasings@creators.demo.test", DEMO_PASSWORD);
            assertThat(call("GET", "/notifications", null).str("$.content[0].type")).isEqualTo("PROFILE_APPROVED");
            asLeo();
            call("POST", "/payouts/withdrawals", "{\"amountCents\":50000,\"speed\":\"STANDARD\"}", key());
            Res n = call("GET", "/notifications", null);
            assertThat(n.str("$.content[0].type")).isEqualTo("PAYOUT_SENT");
            assertThat(n.str("$.content[0].body")).isEqualTo("Sent to HDFC Bank •••• 0189; it arrives by the next working day.");
        }

        @Test
        void sendsEmailSmsAndWhatsAppPerCategoryAndNeedsAValidIndianMobile() throws Exception {
            asLeo();
            Res p = expect(call("GET", "/me/notification-preferences", null), 200, null);
            assertThat(p.body()).contains("{\"category\":\"ORDERS\",\"email\":true,\"sms\":false,\"whatsapp\":false}",
                    "{\"category\":\"PRODUCT_NEWS\",\"email\":false,\"sms\":false,\"whatsapp\":false}", "\"phone\":null");
            String cats = "[{\"category\":\"ORDERS\",\"email\":false,\"sms\":true,\"whatsapp\":true},{\"category\":\"PAYOUTS\",\"email\":true,\"sms\":false,\"whatsapp\":false}]";
            assertThat(expect(call("PUT", "/me/notification-preferences", "{\"phone\":null,\"categories\":" + cats + "}"), 422, null).str("$.errors[0].message"))
                    .isEqualTo("Add a mobile number for SMS or WhatsApp.");
            expect(call("PUT", "/me/notification-preferences", "{\"phone\":\"12345\",\"categories\":" + cats + "}"), 422, null);
            Res saved = expect(call("PUT", "/me/notification-preferences", "{\"phone\":\"98765 43210\",\"categories\":" + cats + "}"), 200, null);
            assertThat(saved.str("$.phone")).isEqualTo("+919876543210");
            // Categories left out are switched off.
            assertThat(saved.body()).contains("{\"category\":\"CAMPAIGNS\",\"email\":false,\"sms\":false,\"whatsapp\":false}");

            long emailsBefore = outbox.findTop50ByToAddressOrderByIdDesc("creator@demo.test").stream().filter(m -> m.getSubject().startsWith("New order from")).count();
            placeOrder();
            List<OutboxMessage> out = outbox.findTop50ByToAddressOrderByIdDesc("+919876543210");
            assertThat(out).extracting(OutboxMessage::getChannel).containsExactlyInAnyOrder("SMS", "WHATSAPP");
            assertThat(out).allMatch(m -> m.getSubject().startsWith("New order from"));
            // Order emails are off now: no new one.
            assertThat(outbox.findTop50ByToAddressOrderByIdDesc("creator@demo.test").stream().filter(m -> m.getSubject().startsWith("New order from")).count()).isEqualTo(emailsBefore);
        }
    }

    @Test
    void maskingRulesMatchTheFrontend() {
        assertThat(ContactMask.mask("write to leo (at) mail (dot) com").text()).isEqualTo("write to [email hidden]");
        assertThat(ContactMask.mask("call +91 98765-43210 today").text()).isEqualTo("call [phone hidden] today");
        assertThat(ContactMask.mask("deliver in 3 days, 2 reels").masked()).isFalse();
        assertThat(ContactMask.mask("order 123456 is fine").masked()).isFalse(); // 6 digits: not a phone
        assertThat(ContactMask.mask("price 1,20,000").masked()).isFalse(); // commas break the run, as in the mock
        assertThat(ContactMask.mask("ref 12 34 567").masked()).isTrue(); // 7 digits with spaces look like a phone
    }
}
