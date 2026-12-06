package com.insuretech.claims.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.insuretech.claims.IntegrationTest;
import com.insuretech.claims.MutableClock;
import com.insuretech.claims.TestClaims;
import com.insuretech.claims.alerts.Alert;
import com.insuretech.claims.alerts.AlertRepository;
import com.insuretech.claims.alerts.AlertState;
import com.insuretech.claims.alerts.AlertType;
import com.insuretech.claims.notify.Notification;
import com.insuretech.claims.notify.NotificationRepository;
import com.insuretech.claims.notify.NotificationStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
@Import(DispatcherTest.Config.class)
class DispatcherTest {

    static final Instant BASE = Instant.parse("2026-12-05T10:00:00Z");

    /** A vendor whose answers the test scripts. Unscripted calls are accepted. */
    static class ScriptedClient implements MessagingClient {
        record Call(OutboundMessage message, String key, String correlationId) {
        }

        final List<Call> calls = new CopyOnWriteArrayList<>();
        final Deque<SendResult> script = new ArrayDeque<>();
        final AtomicInteger counter = new AtomicInteger();
        volatile Runnable onSend; // lets a test change the world while a send is in flight

        void reset() {
            calls.clear();
            script.clear();
            onSend = null;
        }

        void willReturn(SendResult... results) {
            script.addAll(List.of(results));
        }

        @Override
        public SendResult send(OutboundMessage message, String idempotencyKey, String correlationId) {
            calls.add(new Call(message, idempotencyKey, correlationId));
            if (onSend != null) {
                onSend.run();
            }
            SendResult next = script.pollFirst();
            return next != null ? next : new SendResult.Accepted("msg-" + counter.incrementAndGet());
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        ScriptedClient scriptedClient() {
            return new ScriptedClient();
        }

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock();
        }
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    NotificationDispatcher dispatcher;
    @Autowired
    NotificationRepository notifications;
    @Autowired
    AlertRepository alerts;
    @Autowired
    ScriptedClient client;
    @Autowired
    MutableClock clock;
    @Autowired
    SlidingWindowLimiter limiter;

    TestClaims api;

    @BeforeEach
    void setUp() {
        api = new TestClaims(mvc);
        alerts.deleteAll();
        notifications.deleteAll();
        client.reset();
        clock.set(BASE);
        limiter.reset();
    }

    String emailOnlyClaim() throws Exception {
        return api.create("only.email@example.com", null, true, false);
    }

    Notification first(String claim) {
        return notifications.findByClaimIdOrderByCreatedAtAsc(claim).get(0);
    }

    Notification reload(Notification n) {
        return notifications.findById(n.getId()).orElseThrow();
    }

    // ---- outcomes ----

    @Test
    void accepted_marksSent_storesVendorMessageId() throws Exception {
        String claim = emailOnlyClaim();
        client.willReturn(new SendResult.Accepted("vendor-77"));

        assertThat(dispatcher.dispatchDue()).isEqualTo(1);

        Notification n = reload(first(claim));
        assertThat(n.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(n.getVendorMessageId()).isEqualTo("vendor-77");
        assertThat(n.getAttempts()).isEqualTo(1);
        assertThat(n.getLockedUntil()).isNull();
        assertThat(n.getNextAttemptAt()).isNull();
        ScriptedClient.Call call = client.calls.get(0);
        assertThat(call.message().recipient()).isEqualTo("only.email@example.com");
        assertThat(call.message().channel()).isEqualTo("EMAIL");
        assertThat(call.message().template()).isEqualTo("claim-lodged");
        assertThat(call.message().payload().get("body").toString()).contains(claim);
    }

    @Test
    void retryable_returnsToPending_withBackoff_incrementsAttempts() throws Exception {
        String claim = emailOnlyClaim();
        client.willReturn(new SendResult.Retry(null, "vendor error (HTTP 503)"));

        dispatcher.dispatchDue();

        Notification n = reload(first(claim));
        assertThat(n.getStatus()).isEqualTo(NotificationStatus.PENDING);
        assertThat(n.getAttempts()).isEqualTo(1);
        assertThat(n.getLastError()).contains("503");
        assertThat(n.getLockedUntil()).isNull();
        assertThat(n.getNextAttemptAt()).isBetween(BASE.plusMillis(3999), BASE.plusMillis(6001));

        assertThat(dispatcher.dispatchDue()).as("not due yet, so nothing is sent").isZero();
        assertThat(client.calls).hasSize(1);
    }

    @Test
    void rateLimited_honoursRetryAfter() throws Exception {
        String claim = emailOnlyClaim();
        client.willReturn(new SendResult.Retry(Duration.ofSeconds(30), "rate limited (HTTP 429)"));

        dispatcher.dispatchDue();

        assertThat(reload(first(claim)).getNextAttemptAt()).isAfterOrEqualTo(BASE.plusSeconds(30));
    }

    @Test
    void permanentError_marksFailed_andRaisesAlert_withoutFullRecipient() throws Exception {
        String claim = emailOnlyClaim();
        client.willReturn(new SendResult.Permanent("rejected by vendor (HTTP 400)"));

        dispatcher.dispatchDue();

        Notification n = reload(first(claim));
        assertThat(n.getStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(n.getNextAttemptAt()).isNull();
        List<Alert> raised = alerts.findByClaimIdOrderByCreatedAtDesc(claim);
        assertThat(raised).hasSize(1);
        assertThat(raised.get(0).getType()).isEqualTo(AlertType.DELIVERY_FAILED);
        assertThat(raised.get(0).getState()).isEqualTo(AlertState.OPEN);
        assertThat(raised.get(0).getNotificationId()).isEqualTo(n.getId());
        assertThat(raised.get(0).getMessage()).contains(claim).doesNotContain("only.email@example.com");
    }

    @Test
    void exhaustedAttempts_marksFailed_andRaisesAlert() throws Exception {
        String claim = emailOnlyClaim();
        Notification n = first(claim);
        n.setAttempts(14);
        notifications.save(n);
        client.willReturn(new SendResult.Retry(null, "vendor error (HTTP 503)"));

        dispatcher.dispatchDue();

        assertThat(reload(n).getStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(reload(n).getAttempts()).isEqualTo(15);
        assertThat(alerts.findByClaimIdOrderByCreatedAtDesc(claim)).hasSize(1);
    }

    @Test
    void retryBudgetOver12h_marksFailed() throws Exception {
        String claim = emailOnlyClaim();
        clock.advance(Duration.ofHours(12).plusSeconds(1));
        client.willReturn(new SendResult.Retry(null, "vendor error (HTTP 503)"));

        dispatcher.dispatchDue();

        assertThat(reload(first(claim)).getStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(alerts.findByClaimIdOrderByCreatedAtDesc(claim)).hasSize(1);
    }

    // ---- idempotency, leases, ordering ----

    @Test
    void idempotencyKey_isNotificationId_identicalAcrossRetries() throws Exception {
        String claim = emailOnlyClaim();
        client.willReturn(new SendResult.Retry(null, "x"), new SendResult.Retry(null, "x"),
                new SendResult.Accepted("m-1"));

        dispatcher.dispatchDue();
        clock.advance(Duration.ofHours(1));
        dispatcher.dispatchDue();
        clock.advance(Duration.ofHours(1));
        dispatcher.dispatchDue();

        String id = first(claim).getId();
        assertThat(client.calls).extracting(ScriptedClient.Call::key).containsExactly(id, id, id);
        assertThat(reload(first(claim)).getStatus()).isEqualTo(NotificationStatus.SENT);
    }

    @Test
    void expiredLease_isReclaimed_andSentOnce() throws Exception {
        String claim = emailOnlyClaim();
        Notification n = first(claim);
        n.setStatus(NotificationStatus.IN_FLIGHT);
        n.setLockedUntil(BASE.minusSeconds(1)); // a dispatcher died holding this
        notifications.save(n);

        assertThat(dispatcher.dispatchDue()).isEqualTo(1);

        assertThat(reload(n).getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(client.calls).hasSize(1);
    }

    @Test
    void liveLease_isLeftAlone() throws Exception {
        String claim = emailOnlyClaim();
        Notification n = first(claim);
        n.setStatus(NotificationStatus.IN_FLIGHT);
        n.setLockedUntil(BASE.plusSeconds(30));
        notifications.save(n);

        assertThat(dispatcher.dispatchDue()).isZero();

        assertThat(reload(n).getStatus()).isEqualTo(NotificationStatus.IN_FLIGHT);
    }

    @Test
    void laterNotification_waitsForEarlierPendingOnSameClaimAndChannel() throws Exception {
        String claim = emailOnlyClaim();
        api.change(claim, "Under Assessment", null, 0).andExpect(status().isOk());
        client.willReturn(new SendResult.Retry(null, "vendor error (HTTP 503)"));

        assertThat(dispatcher.dispatchDue()).as("only the first notification is eligible").isEqualTo(1);
        assertThat(dispatcher.dispatchDue()).as("first is backing off, second must keep waiting").isZero();

        clock.advance(Duration.ofHours(1));
        assertThat(dispatcher.dispatchDue()).isEqualTo(1); // first, now accepted
        assertThat(dispatcher.dispatchDue()).isEqualTo(1); // now the second is released

        assertThat(client.calls).extracting(c -> c.message().template())
                .containsExactly("claim-lodged", "claim-lodged", "under-assessment");
    }

    @Test
    void failedEarlier_doesNotBlockLater() throws Exception {
        String claim = emailOnlyClaim();
        api.change(claim, "Under Assessment", null, 0).andExpect(status().isOk());
        Notification earlier = first(claim);
        earlier.setStatus(NotificationStatus.FAILED);
        earlier.setNextAttemptAt(null);
        notifications.save(earlier);

        assertThat(dispatcher.dispatchDue()).isEqualTo(1);

        assertThat(client.calls).extracting(c -> c.message().template()).containsExactly("under-assessment");
    }

    @Test
    void undeliverable_isNeverSent() throws Exception {
        api.createWithoutContact();

        assertThat(dispatcher.dispatchDue()).isZero();
        assertThat(client.calls).isEmpty();
    }

    @Test
    void changeStatusRequest_neverCallsVendor() throws Exception {
        String claim = emailOnlyClaim();

        api.change(claim, "Under Assessment", null, 0).andExpect(status().isOk());

        assertThat(client.calls).as("the vendor is only ever called by the dispatcher").isEmpty();
    }

    @Test
    void onePass_attemptsAtMostFourSends_thenTheLimiterReleasesMore() throws Exception {
        for (int i = 0; i < 5; i++) {
            emailOnlyClaim();
        }

        assertThat(dispatcher.dispatchDue()).isEqualTo(4);

        clock.advance(Duration.ofMillis(1100));
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
    }

    // ---- manual retry and alerts ----

    @Test
    void manualRetry_fromFailed_resolvesAlertOnSuccess() throws Exception {
        String claim = emailOnlyClaim();
        client.willReturn(new SendResult.Permanent("rejected by vendor (HTTP 400)"));
        dispatcher.dispatchDue();
        Notification failed = reload(first(claim));
        assertThat(failed.getStatus()).isEqualTo(NotificationStatus.FAILED);

        mvc.perform(post("/api/notifications/" + failed.getId() + "/retry").header("X-Adjuster-Id", "adj-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.attempts").value(0));
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);

        assertThat(reload(failed).getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(alerts.findByClaimIdOrderByCreatedAtDesc(claim)).singleElement()
                .satisfies(a -> assertThat(a.getState()).isEqualTo(AlertState.RESOLVED));
    }

    @Test
    void manualRetry_onNonFailed_returns409_unknownReturns404_missingActorReturns400() throws Exception {
        String claim = emailOnlyClaim();
        String pendingId = first(claim).getId();

        mvc.perform(post("/api/notifications/" + pendingId + "/retry").header("X-Adjuster-Id", "adj-1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_RETRYABLE"));
        mvc.perform(post("/api/notifications/does-not-exist/retry").header("X-Adjuster-Id", "adj-1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOTIFICATION_NOT_FOUND"));
        mvc.perform(post("/api/notifications/" + pendingId + "/retry"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ACTOR_REQUIRED"));
    }

    @Test
    void acknowledgeAlert_setsStateAndActor_andLeavesTheOpenList() throws Exception {
        String claim = api.createWithoutContact();
        Alert alert = alerts.findByClaimIdOrderByCreatedAtDesc(claim).get(0);

        mvc.perform(get("/api/alerts").param("state", "OPEN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].claimNumber").value(claim))
                .andExpect(jsonPath("$[0].type").value("NO_CONTACT"));

        mvc.perform(post("/api/alerts/" + alert.getId() + "/acknowledge").header("X-Adjuster-Id", "adj-5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("ACKNOWLEDGED"));

        Alert after = alerts.findById(alert.getId()).orElseThrow();
        assertThat(after.getState()).isEqualTo(AlertState.ACKNOWLEDGED);
        assertThat(after.getAcknowledgedBy()).isEqualTo("adj-5");
        mvc.perform(get("/api/alerts").param("state", "OPEN")).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void acknowledgeAlert_unknownReturns404_missingActorReturns400() throws Exception {
        mvc.perform(post("/api/alerts/nope/acknowledge").header("X-Adjuster-Id", "adj-5"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ALERT_NOT_FOUND"));
        mvc.perform(post("/api/alerts/nope/acknowledge")).andExpect(status().isBadRequest());
    }

    // ---- final review fixes ----

    @Test
    void hugeRetryAfter_isClampedInsideTheBudget_andNeverStrandsTheRow() throws Exception {
        String claim = emailOnlyClaim();
        client.willReturn(new SendResult.Retry(Duration.ofSeconds(Long.MAX_VALUE / 4), "rate limited (HTTP 429)"));

        dispatcher.dispatchDue();

        Notification n = reload(first(claim));
        assertThat(n.getStatus()).isEqualTo(NotificationStatus.PENDING);
        assertThat(n.getAttempts()).isEqualTo(1);
        assertThat(n.getNextAttemptAt()).isBeforeOrEqualTo(n.getCreatedAt().plus(Duration.ofHours(12)));
    }

    @Test
    void manualRetry_afterTheOriginalBudget_getsAFreshBudget() throws Exception {
        String claim = emailOnlyClaim();
        Notification n = first(claim);
        n.setStatus(NotificationStatus.FAILED);
        n.setNextAttemptAt(null);
        n.setAttempts(15);
        notifications.save(n);
        clock.advance(Duration.ofHours(13));
        mvc.perform(post("/api/notifications/" + n.getId() + "/retry").header("X-Adjuster-Id", "adj-1"))
                .andExpect(status().isOk());
        client.willReturn(new SendResult.Retry(null, "vendor error (HTTP 503)"));

        dispatcher.dispatchDue();

        assertThat(reload(n).getStatus()).as("one failed attempt must not exhaust a fresh budget")
                .isEqualTo(NotificationStatus.PENDING);
    }

    @Test
    void staleOutcome_fromADispatcherThatLostItsLease_isDiscarded() throws Exception {
        String claim = emailOnlyClaim();
        Notification n = first(claim);
        // while our send is in flight another dispatcher takes over and finishes the same row
        client.onSend = () -> {
            Notification other = reload(n);
            other.setStatus(NotificationStatus.SENT);
            other.setVendorMessageId("other-dispatcher");
            other.setLockedUntil(null);
            notifications.save(other);
        };
        client.willReturn(new SendResult.Retry(null, "vendor error (HTTP 503)"));

        dispatcher.dispatchDue();

        Notification after = reload(n);
        assertThat(after.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(after.getVendorMessageId()).isEqualTo("other-dispatcher");
        assertThat(after.getAttempts()).isZero();
    }
}
