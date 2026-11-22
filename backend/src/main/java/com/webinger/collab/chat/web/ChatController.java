package com.webinger.collab.chat.web;

import com.webinger.collab.chat.service.ChatService;
import com.webinger.collab.chat.service.ChatService.ChatMessage;
import com.webinger.collab.chat.service.ChatService.ConversationDto;
import com.webinger.collab.chat.service.ChatService.ConversationList;
import com.webinger.collab.chat.service.ChatService.InquiryAllowance;
import com.webinger.collab.chat.service.ChatService.InquiryInput;
import com.webinger.collab.chat.service.ChatService.MessageInput;
import com.webinger.collab.chat.service.ChatService.MessageList;
import com.webinger.collab.notification.service.NotificationService;
import com.webinger.collab.notification.service.NotificationService.MarkRead;
import com.webinger.collab.notification.service.NotificationService.NotificationPage;
import com.webinger.collab.notification.service.NotificationService.Preferences;
import com.webinger.collab.security.AuthUser;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Chat (FR-50, FR-51), pre-booking inquiries (v3.0), notifications (FR-52) and their preferences (FR-53). */
@RestController
public class ChatController {
    private final ChatService chat;
    private final NotificationService notifications;

    public ChatController(ChatService chat, NotificationService notifications) {
        this.chat = chat;
        this.notifications = notifications;
    }

    @GetMapping("/conversations")
    public ConversationList conversations(@AuthenticationPrincipal AuthUser me) {
        return chat.list(me);
    }

    @PostMapping("/conversations/inquiries")
    @ResponseStatus(HttpStatus.CREATED)
    public ConversationDto inquiry(@AuthenticationPrincipal AuthUser me, @RequestBody InquiryInput body) {
        return chat.startInquiry(me, body);
    }

    @GetMapping("/conversations/inquiries/allowance")
    public InquiryAllowance allowance(@AuthenticationPrincipal AuthUser me) {
        return chat.allowance(me);
    }

    @GetMapping("/conversations/{id}/messages")
    public MessageList messages(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @RequestParam(required = false) String after) {
        return chat.messages(me, id, after);
    }

    @PostMapping("/conversations/{id}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public ChatMessage send(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @RequestBody MessageInput body) {
        return chat.send(me, id, body);
    }

    @PostMapping("/conversations/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        chat.markRead(me, id);
    }

    @GetMapping("/notifications")
    public NotificationPage notifications(@AuthenticationPrincipal AuthUser me, @RequestParam Map<String, String> q) {
        return notifications.list(me, q);
    }

    @PostMapping("/notifications/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void readNotifications(@AuthenticationPrincipal AuthUser me, @RequestBody(required = false) MarkRead body) {
        notifications.markRead(me, body);
    }

    @GetMapping("/me/notification-preferences")
    public Preferences preferences(@AuthenticationPrincipal AuthUser me) {
        return notifications.preferences(me);
    }

    @PutMapping("/me/notification-preferences")
    public Preferences savePreferences(@AuthenticationPrincipal AuthUser me, @RequestBody Preferences body) {
        return notifications.savePreferences(me, body);
    }
}
