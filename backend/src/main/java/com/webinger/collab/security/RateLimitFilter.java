package com.webinger.collab.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Rate limiting (CLAUDE.md §5), after the JWT filter so the caller is known:
 * <ul>
 *   <li>sign-in attempts (password and Google): 10 per 15 minutes per IP address, successful or not;</li>
 *   <li>signed-in users: 100 requests a minute each;</li>
 *   <li>anonymous callers: a per-IP allowance (public search and profiles).</li>
 * </ul>
 * Over the limit: 429 problem+json, code RATE_LIMITED, with a Retry-After header. Uploaded files, health checks, the
 * WebSocket handshake and the demo-only /dev endpoints are not counted. The client IP is the connection's address:
 * behind a load balancer, set server.forward-headers-strategy so it is the real client's.
 */
@Component
@EnableConfigurationProperties(RateLimitProperties.class)
public class RateLimitFilter extends OncePerRequestFilter {
    private final RateLimitProperties props;
    private final ProblemAuthenticationEntryPoint problems;
    private final Clock clock;
    private final SlidingWindowLimiter logins;
    private final SlidingWindowLimiter users;
    private final SlidingWindowLimiter anonymous;

    private final com.webinger.collab.common.monitoring.BusinessMetrics metrics;

    public RateLimitFilter(RateLimitProperties props, ProblemAuthenticationEntryPoint problems, Clock clock, com.webinger.collab.common.monitoring.BusinessMetrics metrics) {
        this.metrics = metrics;
        this.props = props;
        this.problems = problems;
        this.clock = clock;
        this.logins = new SlidingWindowLimiter(props.loginsPerIp(), props.loginWindow());
        this.users = new SlidingWindowLimiter(props.perUserPerMinute(), Duration.ofMinutes(1));
        this.anonymous = new SlidingWindowLimiter(props.anonymousPerMinute(), Duration.ofMinutes(1));
    }

    static String pathOf(HttpServletRequest req) {
        String uri = req.getRequestURI();
        String ctx = req.getContextPath();
        return ctx != null && !ctx.isEmpty() && uri.startsWith(ctx) ? uri.substring(ctx.length()) : uri;
    }

    private static boolean exempt(String method, String path) {
        return "OPTIONS".equals(method) || path.startsWith("/actuator/") || path.equals("/ws") || path.startsWith("/ws/") || path.startsWith("/dev/")
                || ("GET".equals(method) && path.startsWith("/files/")) || path.startsWith("/swagger-ui") || path.startsWith("/v3/api-docs");
    }

    private static boolean signIn(String method, String path) {
        return "POST".equals(method) && (path.equals("/auth/login") || path.equals("/auth/oauth/google"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        String path = pathOf(req);
        if (!props.enabled() || exempt(req.getMethod(), path)) {
            chain.doFilter(req, res);
            return;
        }
        var now = clock.instant();
        String ip = req.getRemoteAddr();
        if (signIn(req.getMethod(), path)) {
            long wait = logins.tryAcquire("login:" + ip, now);
            if (wait > 0) {
                long minutes = (wait + 59) / 60;
                reject(res, wait, "signin", "Too many sign-in attempts. Try again in " + minutes + " minute" + (minutes == 1 ? "" : "s") + ".");
                return;
            }
        }
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        boolean signedIn = a != null && a.getPrincipal() instanceof AuthUser;
        long wait = signedIn ? users.tryAcquire("user:" + ((AuthUser) a.getPrincipal()).userId(), now) : anonymous.tryAcquire("ip:" + ip, now);
        if (wait > 0) {
            reject(res, wait, signedIn ? "user" : "anonymous", "Too many requests. Slow down and try again in " + wait + " second" + (wait == 1 ? "" : "s") + ".");
            return;
        }
        chain.doFilter(req, res);
    }

    private void reject(HttpServletResponse res, long waitSeconds, String kind, String detail) throws IOException {
        metrics.rateLimited(kind);
        res.setHeader("Retry-After", String.valueOf(waitSeconds));
        problems.write(res, HttpStatus.TOO_MANY_REQUESTS, detail, "RATE_LIMITED");
    }

    /** Forgets callers who have gone quiet. */
    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT5M")
    public void sweep() {
        var now = clock.instant();
        logins.sweep(now);
        users.sweep(now);
        anonymous.sweep(now);
    }
}
