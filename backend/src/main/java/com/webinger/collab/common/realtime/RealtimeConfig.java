package com.webinger.collab.common.realtime;

import com.webinger.collab.security.AuthUser;
import com.webinger.collab.security.JwtAuthFilter;
import java.security.Principal;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * Real-time updates (FR-50, FR-52): STOMP over WebSocket at /api/v1/ws. The client sends its access token in the
 * CONNECT frame (`Authorization: Bearer …`, as frontend/src/lib/realtime.ts does) and subscribes to
 * /user/queue/messages and /user/queue/notifications; each user only receives their own. Simple in-memory
 * broker for one instance; a Redis relay replaces it when the API runs on more than one (CLAUDE.md §6).
 */
@Configuration
@EnableWebSocketMessageBroker
public class RealtimeConfig implements WebSocketMessageBrokerConfigurer {
    private final JwtAuthFilter jwt;
    private final org.springframework.core.env.Environment env;

    public RealtimeConfig(JwtAuthFilter jwt, org.springframework.core.env.Environment env) {
        this.jwt = jwt;
        this.env = env;
    }

    /** The user principal on a STOMP session: the user's public id, which /user/… destinations are keyed by. */
    public record StompUser(AuthUser user) implements Principal {
        @Override
        public String getName() {
            return user.publicId();
        }
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws").setAllowedOriginPatterns(env.getProperty("app.web-base-url", "http://localhost:5173"), "http://localhost:*");
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/queue");
        registry.setUserDestinationPrefix("/user");
        registry.setApplicationDestinationPrefixes("/app");
    }

    /** CONNECT needs a valid access token; clients may only subscribe to their own /user/queue/… topics. */
    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor a = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
                if (a == null || a.getCommand() == null) return message;
                if (a.getCommand() == StompCommand.CONNECT) {
                    String header = a.getFirstNativeHeader("Authorization");
                    String token = header != null && header.startsWith("Bearer ") ? header.substring(7).trim() : "";
                    AuthUser me = jwt.principalOf(token).orElseThrow(() -> new MessageDeliveryException("Please sign in."));
                    a.setUser(new StompUser(me));
                } else if (a.getCommand() == StompCommand.SUBSCRIBE) {
                    String dest = a.getDestination();
                    if (a.getUser() == null || dest == null || !dest.startsWith("/user/queue/")) throw new MessageDeliveryException("Subscribe to /user/queue/… only.");
                } else if (a.getCommand() == StompCommand.SEND) {
                    throw new MessageDeliveryException("Send messages through the REST API.");
                }
                return message;
            }
        });
    }
}
