package com.webinger.collab.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Stateless API: the access token travels in the Authorization header, so CSRF protection is not needed for
 * it. The refresh cookie is httpOnly, SameSite=Lax and limited to /api/v1/auth, and refresh returns the new
 * token in the body (another site cannot read it). Paths here are relative to the /api/v1 context path.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http, JwtAuthFilter jwtFilter, RateLimitFilter rateLimit, ProblemAuthenticationEntryPoint problems,
            com.webinger.collab.common.monitoring.MetricsAccess metricsAccess) throws Exception {
        http.csrf(c -> c.disable())
                .cors(c -> {})
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .logout(l -> l.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(e -> e.authenticationEntryPoint(problems).accessDeniedHandler(problems))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.POST, "/auth/verify-email/resend").authenticated()
                        .requestMatchers("/auth/**").permitAll()
                        .requestMatchers("/dev/**").permitAll() // only registered in demo mode (DevController)
                        // Public discovery (FR-15, FR-20): the workspace under /creators/me stays signed-in only.
                        .requestMatchers("/creators/me", "/creators/me/**").authenticated()
                        .requestMatchers(HttpMethod.GET, "/creators", "/creators/*").permitAll()
                        .requestMatchers(HttpMethod.GET, "/fees").permitAll()
                        .requestMatchers(HttpMethod.GET, "/referrals/*").permitAll() // v3.3 sign-up banner
                        // STOMP handshake: the access token is checked on CONNECT (RealtimeConfig), not on the HTTP upgrade.
                        .requestMatchers("/ws", "/ws/**").permitAll()
                        // Stand-ins for S3: the upload URL is signed, uploaded files are public (like CloudFront).
                        .requestMatchers(HttpMethod.PUT, "/files/uploads/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/files/**").permitAll()
                        // Health (incl. the liveness/readiness probes) and build info are public; metrics are for Prometheus or admins.
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/actuator/prometheus").access(metricsAccess)
                        .requestMatchers("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated())
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                // After the JWT filter, so the limit can be per user (CLAUDE.md §5).
                .addFilterAfter(rateLimit, JwtAuthFilter.class);
        return http.build();
    }

    /** The JWT filter runs inside the security chain only, not a second time as a plain servlet filter. */
    @Bean
    org.springframework.boot.web.servlet.FilterRegistrationBean<JwtAuthFilter> jwtFilterRegistration(JwtAuthFilter f) {
        var r = new org.springframework.boot.web.servlet.FilterRegistrationBean<>(f);
        r.setEnabled(false);
        return r;
    }

    /** The rate-limit filter, like the JWT filter, runs inside the security chain only. */
    @Bean
    org.springframework.boot.web.servlet.FilterRegistrationBean<RateLimitFilter> rateLimitFilterRegistration(RateLimitFilter f) {
        var r = new org.springframework.boot.web.servlet.FilterRegistrationBean<>(f);
        r.setEnabled(false);
        return r;
    }

    /** BCrypt cost 12 (CLAUDE.md §5). */
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }
}
