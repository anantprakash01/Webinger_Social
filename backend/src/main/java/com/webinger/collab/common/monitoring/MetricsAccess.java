package com.webinger.collab.common.monitoring;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

/**
 * Who may read /actuator/prometheus: Prometheus with HTTP Basic auth (user "prometheus", password METRICS_PASSWORD),
 * or a signed-in admin. With no password set, only admins. The metrics never contain personal data, but they do show
 * volumes and errors, so they are not public.
 */
@Component
public class MetricsAccess implements AuthorizationManager<RequestAuthorizationContext> {
    private final String password;

    public MetricsAccess(@Value("${app.monitoring.metrics-password:}") String password) {
        this.password = password == null ? "" : password;
    }

    @Override
    public AuthorizationDecision authorize(Supplier<? extends Authentication> auth, RequestAuthorizationContext ctx) {
        Authentication a = auth.get();
        boolean admin = a != null && a.getAuthorities().stream().anyMatch(g -> "ROLE_ADMIN".equals(g.getAuthority()));
        return new AuthorizationDecision(admin || prometheus(ctx.getRequest()));
    }

    private boolean prometheus(HttpServletRequest req) {
        String header = req.getHeader("Authorization");
        if (password.isEmpty() || header == null || !header.startsWith("Basic ")) return false;
        String decoded;
        try {
            decoded = new String(Base64.getDecoder().decode(header.substring(6).trim()), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return false;
        }
        byte[] expected = ("prometheus:" + password).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, decoded.getBytes(StandardCharsets.UTF_8));
    }
}
