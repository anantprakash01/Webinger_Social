package com.webinger.collab.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Rate limits (CLAUDE.md §5): 100 requests a minute per signed-in user and 10 sign-in attempts per 15 minutes per IP
 * address. Anonymous requests (public search and profiles) get a per-IP allowance. Off in the test profile.
 */
@ConfigurationProperties(prefix = "app.rate-limit")
public record RateLimitProperties(Boolean enabled, Integer perUserPerMinute, Integer anonymousPerMinute, Integer loginsPerIp, Duration loginWindow) {
    public RateLimitProperties {
        if (enabled == null) enabled = true;
        if (perUserPerMinute == null) perUserPerMinute = 100;
        if (anonymousPerMinute == null) anonymousPerMinute = 300;
        if (loginsPerIp == null) loginsPerIp = 10;
        if (loginWindow == null) loginWindow = Duration.ofMinutes(15);
    }
}
