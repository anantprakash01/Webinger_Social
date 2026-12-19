package com.webinger.collab.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/** A deployed API must not start with the development secrets from application.yml (CLAUDE.md rule 7). */
class SecretsCheckTest {
    static MockEnvironment good() {
        return new MockEnvironment()
                .withProperty("app.jwt-secret", "x".repeat(48))
                .withProperty("app.razorpay.key-secret", "uat-simulated-signing-secret")
                .withProperty("spring.datasource.password", "a-real-password")
                .withProperty("app.cookie-secure", "true");
    }

    @Test
    void startsWithRealSettings() {
        assertThat(SecretsCheck.problems(good())).isEmpty();
        new SecretsCheck(good()).afterPropertiesSet();
    }

    @Test
    void refusesEachDevelopmentValue() {
        assertThat(SecretsCheck.problems(good().withProperty("app.jwt-secret", SecretsCheck.DEV_JWT_SECRET))).singleElement().asString().contains("JWT_SECRET");
        assertThat(SecretsCheck.problems(good().withProperty("app.jwt-secret", "short"))).singleElement().asString().contains("at least 32");
        assertThat(SecretsCheck.problems(good().withProperty("app.razorpay.key-secret", SecretsCheck.DEV_RAZORPAY_SECRET))).singleElement().asString()
                .contains("RAZORPAY_KEY_SECRET");
        assertThat(SecretsCheck.problems(good().withProperty("app.razorpay.key-secret", ""))).singleElement().asString().contains("RAZORPAY_KEY_SECRET");
        assertThat(SecretsCheck.problems(good().withProperty("spring.datasource.password", SecretsCheck.DEV_DB_PASSWORD))).singleElement().asString()
                .contains("DB_PASSWORD");
        assertThat(SecretsCheck.problems(good().withProperty("app.cookie-secure", "false"))).singleElement().asString().contains("COOKIE_SECURE");
    }

    @Test
    void stopsStartupWithEveryProblemListed() {
        MockEnvironment dev = new MockEnvironment()
                .withProperty("app.jwt-secret", SecretsCheck.DEV_JWT_SECRET)
                .withProperty("app.razorpay.key-secret", SecretsCheck.DEV_RAZORPAY_SECRET)
                .withProperty("spring.datasource.password", SecretsCheck.DEV_DB_PASSWORD)
                .withProperty("app.cookie-secure", "false");
        assertThatThrownBy(() -> new SecretsCheck(dev).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContainingAll("JWT_SECRET", "RAZORPAY_KEY_SECRET", "DB_PASSWORD", "COOKIE_SECURE", "APP_ALLOW_DEV_SECRETS=true");
    }

    @Test
    void aDeveloperMachineMayAllowThem() {
        MockEnvironment dev = new MockEnvironment().withProperty("app.allow-dev-secrets", "true").withProperty("app.jwt-secret", SecretsCheck.DEV_JWT_SECRET);
        new SecretsCheck(dev).afterPropertiesSet();
    }
}
