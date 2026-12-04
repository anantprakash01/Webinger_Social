package com.webinger.collab.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.jayway.jsonpath.JsonPath;
import com.webinger.collab.support.ApiTest;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;

/**
 * Rate limits (CLAUDE.md §5), switched on here with small numbers: 3 sign-ins per 15 minutes per IP, 5 requests a
 * minute per user or anonymous IP. Each test uses its own addresses, because the counters live outside the
 * rolled-back test transaction.
 */
@TestPropertySource(properties = { "app.rate-limit.enabled=true", "app.rate-limit.logins-per-ip=3", "app.rate-limit.per-user-per-minute=5",
        "app.rate-limit.anonymous-per-minute=5" })
class RateLimitApiTest extends ApiTest {
    static final AtomicInteger IPS = new AtomicInteger(10);

    static String newIp() {
        return "10.9.0." + IPS.incrementAndGet();
    }

    MockHttpServletResponse send(String method, String path, String json, String ip, String token) throws Exception {
        var b = request(HttpMethod.valueOf(method), "/api/v1" + path).contextPath("/api/v1").accept(MediaType.APPLICATION_JSON).with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
        if (json != null) b.contentType(MediaType.APPLICATION_JSON).content(json);
        if (token != null) b.header("Authorization", "Bearer " + token);
        return mvc.perform(b).andReturn().getResponse();
    }

    static String creds(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    @Test
    void signInAttemptsAreLimitedPerAddressWhetherTheySucceedOrNot() throws Exception {
        String ip = newIp();
        assertThat(send("POST", "/auth/login", creds("brand@demo.test", "wrong-one"), ip, null).getStatus()).isEqualTo(401);
        assertThat(send("POST", "/auth/login", creds("brand@demo.test", "wrong-two"), ip, null).getStatus()).isEqualTo(401);
        assertThat(send("POST", "/auth/login", creds("brand@demo.test", DEMO_PASSWORD), ip, null).getStatus()).isEqualTo(200);
        MockHttpServletResponse blocked = send("POST", "/auth/login", creds("brand@demo.test", DEMO_PASSWORD), ip, null);
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getContentType()).startsWith("application/problem+json");
        assertThat((String) JsonPath.read(blocked.getContentAsString(), "$.code")).isEqualTo("RATE_LIMITED");
        assertThat((String) JsonPath.read(blocked.getContentAsString(), "$.detail")).isEqualTo("Too many sign-in attempts. Try again in 15 minutes.");
        assertThat(Long.parseLong(blocked.getHeader("Retry-After"))).isBetween(1L, 900L);
        // Google sign-in counts against the same allowance.
        assertThat(send("POST", "/auth/oauth/google", "{\"idToken\":\"x\"}", ip, null).getStatus()).isEqualTo(429);
        // Another address is not affected; after 15 minutes this one may try again.
        assertThat(send("POST", "/auth/login", creds("brand@demo.test", DEMO_PASSWORD), newIp(), null).getStatus()).isEqualTo(200);
        clock.advance(Duration.ofMinutes(15).plusSeconds(1));
        assertThat(send("POST", "/auth/login", creds("brand@demo.test", DEMO_PASSWORD), ip, null).getStatus()).isEqualTo(200);
    }

    @Test
    void aSignedInUserGetsTheirOwnAllowanceWhicheverAddressTheyUse() throws Exception {
        String token = JsonPath.read(send("POST", "/auth/login", creds("creator@demo.test", DEMO_PASSWORD), newIp(), null).getContentAsString(), "$.accessToken");
        String other = JsonPath.read(send("POST", "/auth/login", creds("admin@demo.test", DEMO_PASSWORD), newIp(), null).getContentAsString(), "$.accessToken");
        for (int i = 0; i < 5; i++) assertThat(send("GET", "/me", null, newIp(), token).getStatus()).as("request %d", i + 1).isEqualTo(200);
        MockHttpServletResponse blocked = send("GET", "/me", null, newIp(), token);
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat((String) JsonPath.read(blocked.getContentAsString(), "$.detail")).startsWith("Too many requests. Slow down and try again in ");
        assertThat(blocked.getHeader("Retry-After")).isNotNull();
        // Someone else is not slowed down.
        assertThat(send("GET", "/me", null, newIp(), other).getStatus()).isEqualTo(200);
        clock.advance(Duration.ofSeconds(61));
        assertThat(send("GET", "/me", null, newIp(), token).getStatus()).isEqualTo(200);
    }

    @Test
    void anonymousCallersAreLimitedPerAddressAndFilesAreNotCounted() throws Exception {
        String ip = newIp();
        for (int i = 0; i < 5; i++) assertThat(send("GET", "/fees", null, ip, null).getStatus()).isEqualTo(200);
        assertThat(send("GET", "/creators?size=1", null, ip, null).getStatus()).isEqualTo(429);
        assertThat(send("GET", "/fees", null, newIp(), null).getStatus()).isEqualTo(200);
        // Images and health checks never count.
        for (int i = 0; i < 10; i++) assertThat(send("GET", "/files/nothing-here.png", null, ip, null).getStatus()).isNotEqualTo(429);
        assertThat(send("GET", "/actuator/health", null, ip, null).getStatus()).isNotEqualTo(429);
    }
}
