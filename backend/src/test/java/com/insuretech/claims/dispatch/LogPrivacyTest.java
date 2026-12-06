package com.insuretech.claims.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.insuretech.claims.IntegrationTest;
import com.insuretech.claims.MutableClock;
import com.insuretech.claims.TestClaims;
import com.insuretech.claims.alerts.AlertRepository;
import com.insuretech.claims.notify.Notification;
import com.insuretech.claims.notify.NotificationRepository;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
@Import(DispatcherTest.Config.class)
@ExtendWith(OutputCaptureExtension.class)
class LogPrivacyTest {

    static final String EMAIL = "priya.n@example.com";
    static final String PHONE = "+15550000001";

    @Autowired
    MockMvc mvc;
    @Autowired
    NotificationDispatcher dispatcher;
    @Autowired
    NotificationRepository notifications;
    @Autowired
    AlertRepository alerts;
    @Autowired
    DispatcherTest.ScriptedClient client;
    @Autowired
    MutableClock clock;
    @Autowired
    SlidingWindowLimiter limiter;

    @BeforeEach
    void setUp() {
        alerts.deleteAll();
        notifications.deleteAll();
        client.reset();
        clock.set(Instant.parse("2026-12-05T10:00:00Z"));
        limiter.reset();
    }

    @Test
    void dispatcherLogs_neverContainFullEmailOrPhone(CapturedOutput output) throws Exception {
        TestClaims api = new TestClaims(mvc);
        String claim = api.create(EMAIL, PHONE, true, true);
        // email is refused for good (raises the alert log line), SMS goes through (success log line)
        client.willReturn(new SendResult.Permanent("rejected by vendor (HTTP 400)"),
                new SendResult.Accepted("vendor-1"));

        dispatcher.dispatchDue();

        List<Notification> sent = notifications.findByClaimIdOrderByCreatedAtAsc(claim);
        assertThat(sent).hasSize(2);
        assertThat(output.getAll()).doesNotContain(EMAIL).doesNotContain(PHONE);
        assertThat(output.getAll()).contains(sent.get(0).getId()).contains(sent.get(1).getId());
    }

    @Test
    void everyDispatcherLogLineCarriesTheCorrelationId(CapturedOutput output) throws Exception {
        TestClaims api = new TestClaims(mvc);
        String claim = api.create(EMAIL, null, true, false);
        mvc.perform(post("/api/claims/" + claim + "/status").header("X-Adjuster-Id", "adj-1")
                        .header("X-Correlation-Id", "corr-log-1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toStatus\":\"Under Assessment\",\"version\":0}"))
                .andExpect(status().isOk());
        client.willReturn(new SendResult.Accepted("vendor-1"), new SendResult.Accepted("vendor-2"));

        dispatcher.dispatchDue(); // claim-lodged, created without a caller id
        dispatcher.dispatchDue(); // under-assessment, caused by the request with corr-log-1

        assertThat(client.calls).hasSize(2);
        assertThat(client.calls.get(0).correlationId()).isNotBlank();
        assertThat(client.calls.get(1).correlationId()).isEqualTo("corr-log-1");
        assertThat(output.getAll()).contains("corr-log-1");
    }
}
