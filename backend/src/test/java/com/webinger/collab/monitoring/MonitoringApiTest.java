package com.webinger.collab.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.webinger.collab.common.monitoring.BusinessMetrics;
import com.webinger.collab.common.web.GlobalExceptionHandler;
import com.webinger.collab.support.ApiTest;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;

/** Monitoring: request ids, health and metrics access, and the marketplace's own metrics. */
@TestPropertySource(properties = "app.monitoring.metrics-password=test-metrics-pass")
class MonitoringApiTest extends ApiTest {
    @Autowired
    MeterRegistry registry;

    @Autowired
    GlobalExceptionHandler errors;

    MockHttpServletResponse raw(String path, String authHeader, String requestId) throws Exception {
        var b = get("/api/v1" + path).contextPath("/api/v1");
        if (authHeader != null) b.header("Authorization", authHeader);
        if (requestId != null) b.header("X-Request-Id", requestId);
        return mvc.perform(b).andReturn().getResponse();
    }

    static String basic(String user, String password) {
        return "Basic " + Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    double count(String name, String... tags) {
        var c = registry.find(name).tags(tags).counter();
        return c == null ? 0 : c.count();
    }

    @Test
    void everyResponseCarriesARequestIdAndAWellFormedIncomingOneIsKept() throws Exception {
        String id = raw("/fees", null, null).getHeader("X-Request-Id");
        assertThat(id).hasSize(26);
        assertThat(raw("/fees", null, null).getHeader("X-Request-Id")).isNotEqualTo(id);
        assertThat(raw("/fees", null, "lb-7f3a9c2e41").getHeader("X-Request-Id")).isEqualTo("lb-7f3a9c2e41");
        // Anything that could inject into logs is replaced.
        assertThat(raw("/fees", null, "bad id\nwith newline").getHeader("X-Request-Id")).hasSize(26);
        // Errors too, so a user's report can be matched to the logs.
        assertThat(raw("/orders", null, null).getHeader("X-Request-Id")).hasSize(26);
    }

    @Test
    void healthIsPublicButOnlyAdminsSeeTheDetails() throws Exception {
        MockHttpServletResponse anon = raw("/actuator/health", null, null);
        assertThat(anon.getStatus()).isEqualTo(200);
        assertThat(anon.getContentAsString()).contains("\"status\":\"UP\"").doesNotContain("components");
        assertThat(raw("/actuator/health/liveness", null, null).getStatus()).isEqualTo(200);
        assertThat(raw("/actuator/health/readiness", null, null).getStatus()).isEqualTo(200);
        String token = login("admin@demo.test", DEMO_PASSWORD).str("$.accessToken");
        assertThat(raw("/actuator/health", "Bearer " + token, null).getContentAsString()).contains("\"db\"");
        assertThat(raw("/actuator/info", null, null).getContentAsString()).contains("\"build\"").contains("Webinger Collab API");
    }

    @Test
    void metricsAreForPrometheusWithItsPasswordOrForAdmins() throws Exception {
        assertThat(raw("/actuator/prometheus", null, null).getStatus()).isEqualTo(401);
        assertThat(raw("/actuator/prometheus", basic("prometheus", "wrong"), null).getStatus()).isEqualTo(401);
        String brand = login("brand@demo.test", DEMO_PASSWORD).str("$.accessToken");
        assertThat(raw("/actuator/prometheus", "Bearer " + brand, null).getStatus()).isEqualTo(403);
        String admin = login("admin@demo.test", DEMO_PASSWORD).str("$.accessToken");
        assertThat(raw("/actuator/prometheus", "Bearer " + admin, null).getStatus()).isEqualTo(200);

        raw("/fees", null, null);
        MockHttpServletResponse scrape = raw("/actuator/prometheus", basic("prometheus", "test-metrics-pass"), null);
        assertThat(scrape.getStatus()).isEqualTo(200);
        String body = scrape.getContentAsString();
        assertThat(body).contains("http_server_requests_seconds_bucket").contains("application=\"collab\"").contains("collab_outbox_pending_emails")
                .contains("collab_reconciliation_mismatches").contains("jvm_memory_used_bytes").contains("hikaricp_connections");
        // The alert rules and dashboard match endpoints without the /api/v1 prefix, e.g. uri="/orders".
        assertThat(body).containsPattern("http_server_requests_seconds_count\\{[^}]*uri=\"/fees\"");
    }

    @Test
    void aBadAcceptHeaderIsA406NotAnUnexpectedError() throws Exception {
        double before = count("collab.errors.unhandled");
        String pass = basic("prometheus", "test-metrics-pass");
        // The header Prometheus 3.1 really sends by default: "escaping" twice on one entry.
        String broken = "application/openmetrics-text;version=1.0.0;escaping=allow-utf-8;q=0.6,"
                + "text/plain;version=1.0.0;escaping=allow-utf-8;escaping=allow-utf-8;q=0.4,*/*;q=0.2";
        var res = mvc.perform(get("/api/v1/actuator/prometheus").contextPath("/api/v1").header("Authorization", pass).header("Accept", broken)).andReturn().getResponse();
        assertThat(res.getStatus()).isEqualTo(406);
        assertThat(count("collab.errors.unhandled")).isEqualTo(before);
        // What monitoring/prometheus.yml asks for with scrape_protocols: OpenMetrics 1.0.0, then the classic text format.
        String configured = "application/openmetrics-text;version=1.0.0;escaping=allow-utf-8;q=0.5,text/plain;version=0.0.4;escaping=allow-utf-8;q=0.4,*/*;q=0.3";
        var ok = mvc.perform(get("/api/v1/actuator/prometheus").contextPath("/api/v1").header("Authorization", pass).header("Accept", configured)).andReturn().getResponse();
        assertThat(ok.getStatus()).isEqualTo(200);
        assertThat(ok.getContentType()).startsWith("application/openmetrics-text");
    }

    @Test
    void businessEventsAreCounted() throws Exception {
        login("brand@demo.test", DEMO_PASSWORD);
        double declinedBefore = count("collab.payments.failed", "reason", "DECLINED");
        String session = call("POST", "/payments/sessions", "{\"purpose\":\"ORDER\",\"amountCents\":670800}").str("$.id");
        assertThat(call("POST", "/dev/razorpay/pay", "{\"sessionId\":\"" + session + "\",\"method\":\"UPI\",\"vpa\":\"failure@razorpay\"}").status()).isEqualTo(402);
        assertThat(count("collab.payments.failed", "reason", "DECLINED")).isEqualTo(declinedBefore + 1);

        String pending = call("GET", "/orders?status=PENDING_ACCEPTANCE", null).str("$.content[0].id");
        double cancelsBefore = count("collab.order.events", "type", "CANCEL");
        assertThat(call("POST", "/orders/" + pending + "/cancel", null, "monitoring-cancel-1").status()).isEqualTo(200);
        assertThat(count("collab.order.events", "type", "CANCEL")).isEqualTo(cancelsBefore + 1);
    }

    @Test
    void anUnexpectedErrorIsCountedAndAnswersAPlain500() {
        double before = count("collab.errors.unhandled");
        var res = errors.unexpected(new IllegalStateException("boom"));
        assertThat(res.getStatusCode().value()).isEqualTo(500);
        assertThat(res.getBody().detail()).isEqualTo("Something went wrong on our side.");
        assertThat(count("collab.errors.unhandled")).isEqualTo(before + 1);
    }

    @Test
    void jobRunsArePublishedAsTimestamps() {
        BusinessMetrics m = new BusinessMetrics(registry, appClock);
        m.jobRan("test-job");
        assertThat(registry.find("collab.job.last.success").tags("job", "test-job").gauge().value()).isEqualTo(appClock.instant().getEpochSecond());
    }
}
