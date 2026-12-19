package com.webinger.collab.common;

import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Refuses to start a deployed API with development values (CLAUDE.md rule 7: secrets never in code). The defaults in
 * application.yml exist so a developer can run the app with no setup; a server that forgot an environment variable
 * would otherwise sign logins with a key published in the repository, or send the refresh cookie without Secure.
 *
 * Checked unless {@code app.allow-dev-secrets=true} (the h2 and test profiles, or APP_ALLOW_DEV_SECRETS=true for a
 * local MySQL run): JWT_SECRET, RAZORPAY_KEY_SECRET, DB_PASSWORD and COOKIE_SECURE.
 */
@Component
public class SecretsCheck implements InitializingBean {
    private static final Logger log = LoggerFactory.getLogger(SecretsCheck.class);

    static final String DEV_JWT_SECRET = "dev-only-secret-change-me-0123456789abcdef";
    static final String DEV_RAZORPAY_SECRET = "dev-only-razorpay-secret-change-me";
    static final String DEV_DB_PASSWORD = "collab-dev-password";
    static final int MIN_JWT_SECRET_LENGTH = 32;

    private final Environment env;

    public SecretsCheck(Environment env) {
        this.env = env;
    }

    /** What is wrong with the current settings; empty when the API may start. */
    public static List<String> problems(Environment env) {
        List<String> out = new ArrayList<>();
        String jwt = env.getProperty("app.jwt-secret", "");
        if (jwt.equals(DEV_JWT_SECRET)) out.add("JWT_SECRET is the development key from application.yml.");
        else if (jwt.length() < MIN_JWT_SECRET_LENGTH) out.add("JWT_SECRET must be at least " + MIN_JWT_SECRET_LENGTH + " characters.");
        if (env.getProperty("app.razorpay.key-secret", "").equals(DEV_RAZORPAY_SECRET) || env.getProperty("app.razorpay.key-secret", "").isBlank()) {
            out.add("RAZORPAY_KEY_SECRET is not set (in demo mode any random value works: it signs the simulated payments).");
        }
        if (env.getProperty("spring.datasource.password", "").equals(DEV_DB_PASSWORD)) out.add("DB_PASSWORD is the development password from application.yml.");
        if (!env.getProperty("app.cookie-secure", Boolean.class, false)) out.add("COOKIE_SECURE must be true (the site is served over HTTPS).");
        return out;
    }

    @Override
    public void afterPropertiesSet() {
        if (env.getProperty("app.allow-dev-secrets", Boolean.class, false)) {
            log.warn("Development secrets allowed (app.allow-dev-secrets=true). Never use this setting on a server.");
            return;
        }
        List<String> problems = problems(env);
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Refusing to start with development settings:\n  - " + String.join("\n  - ", problems)
                    + "\nSet them in the environment, or set APP_ALLOW_DEV_SECRETS=true on a developer machine.");
        }
    }
}
