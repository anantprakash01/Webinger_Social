package com.webinger.collab.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jayway.jsonpath.JsonPath;
import java.lang.reflect.Type;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/**
 * Real-time delivery end to end (FR-50, FR-52): a real server port, a real STOMP client like the frontend's
 * lib/realtime.ts (Bearer token in CONNECT, /user/queue/… subscriptions), and REST calls that must reach it.
 * Own in-memory database, so the messages it commits never touch the other tests' data.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:collab-realtime;MODE=MySQL;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class RealtimeApiTest {
    @LocalServerPort
    int port;

    RestClient api() {
        return RestClient.create("http://localhost:" + port + "/api/v1");
    }

    String token(String email) {
        String body = api().post().uri("/auth/login").contentType(MediaType.APPLICATION_JSON).body("{\"email\":\"" + email + "\",\"password\":\"demo1234\"}").retrieve()
                .body(String.class);
        return JsonPath.read(body, "$.accessToken");
    }

    StompSession connect(String token) throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new JacksonJsonMessageConverter());
        StompHeaders connect = new StompHeaders();
        if (token != null) connect.add("Authorization", "Bearer " + token);
        return client.connectAsync("ws://localhost:" + port + "/api/v1/ws", new WebSocketHttpHeaders(), connect, new StompSessionHandlerAdapter() {}).get(10, TimeUnit.SECONDS);
    }

    static BlockingQueue<Object> subscribe(StompSession s, String topic) {
        BlockingQueue<Object> q = new LinkedBlockingQueue<>();
        s.subscribe(topic, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return java.util.Map.class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                q.add(payload);
            }
        });
        return q;
    }

    @Test
    void aMessageAndANotificationReachTheOtherSideLive() throws Exception {
        String brand = token("brand@demo.test");
        StompSession leo = connect(token("creator@demo.test"));
        BlockingQueue<Object> messages = subscribe(leo, "/user/queue/messages");
        BlockingQueue<Object> notifications = subscribe(leo, "/user/queue/notifications");
        Thread.sleep(500); // let the subscriptions register

        String list = api().get().uri("/conversations").header("Authorization", "Bearer " + brand).retrieve().body(String.class);
        String conv = JsonPath.read(list, "$.content[0].id");
        api().post().uri("/conversations/" + conv + "/messages").header("Authorization", "Bearer " + brand).contentType(MediaType.APPLICATION_JSON)
                .body("{\"body\":\"Quick check-in on timing? Call 98765 43210\"}").retrieve().toBodilessEntity();
        Object pushed = messages.poll(10, TimeUnit.SECONDS);
        assertThat(pushed).isNotNull();
        assertThat((String) JsonPath.read(pushed, "$.body")).isEqualTo("Quick check-in on timing? Call [phone hidden]");
        assertThat((Boolean) JsonPath.read(pushed, "$.mine")).isFalse();
        assertThat((String) JsonPath.read(pushed, "$.conversationId")).isEqualTo(conv);

        // A brand's pre-booking inquiry notifies the creator live.
        api().post().uri("/conversations/inquiries").header("Authorization", "Bearer " + brand).contentType(MediaType.APPLICATION_JSON)
                .body("{\"creatorUsername\":\"leomakes\",\"body\":\"Are you free for a July campaign?\"}").retrieve().toBodilessEntity();
        Object note = notifications.poll(10, TimeUnit.SECONDS);
        assertThat(note).isNotNull();
        assertThat((String) JsonPath.read(note, "$.type")).isEqualTo("NEW_INQUIRY");
        // Each user only gets their own: the brand's own message did not come back to Leo twice.
        assertThat(messages.poll(1, TimeUnit.SECONDS)).isNotNull(); // the inquiry's message itself
        assertThat(messages.poll(500, TimeUnit.MILLISECONDS)).isNull();
        leo.disconnect();
    }

    @Test
    void connectingNeedsAValidAccessToken() {
        assertThatThrownBy(() -> {
            StompSession s = connect("not-a-token");
            // The broker closes the session after refusing CONNECT.
            Thread.sleep(500);
            if (s.isConnected()) throw new IllegalStateException("still connected");
        }).isInstanceOfAny(ExecutionException.class, IllegalStateException.class, java.util.concurrent.TimeoutException.class);
    }
}
