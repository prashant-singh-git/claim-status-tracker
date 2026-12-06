package com.insuretech.claims.dispatch;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.insuretech.claims.alerts.Alert;
import com.insuretech.claims.alerts.AlertRepository;
import com.insuretech.claims.alerts.AlertState;
import com.insuretech.claims.alerts.AlertType;
import com.insuretech.claims.claims.ClaimStatusHistory;
import com.insuretech.claims.claims.ClaimStatusHistoryRepository;
import com.insuretech.claims.notify.Notification;
import com.insuretech.claims.notify.NotificationRepository;
import com.insuretech.claims.notify.NotificationStatus;
import com.insuretech.claims.web.CorrelationIdFilter;
import com.insuretech.claims.web.PiiMasker;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends outbox rows to the vendor, outside the adjuster's request and outside any database transaction while the
 * network call is in flight. Each row is leased before sending (a crashed dispatcher's lease expires and the row is
 * picked up again), sent with the notification id as idempotency key, and the outcome is applied in a short
 * transaction.
 */
@Component
public class NotificationDispatcher {

    private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);
    private static final Duration LEASE = Duration.ofSeconds(30);
    private static final int BATCH = 20;
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() { };

    private final NotificationRepository notifications;
    private final AlertRepository alerts;
    private final ClaimStatusHistoryRepository history;
    private final MessagingClient client;
    private final RetryPolicy policy;
    private final Clock clock;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final SlidingWindowLimiter limiter;
    private final Random random = new Random();

    public NotificationDispatcher(NotificationRepository notifications, AlertRepository alerts,
                                  ClaimStatusHistoryRepository history,
                                  MessagingClient client, RetryPolicy policy, Clock clock, ObjectMapper json,
                                  PlatformTransactionManager txManager, SlidingWindowLimiter limiter) {
        this.notifications = notifications;
        this.alerts = alerts;
        this.history = history;
        this.client = client;
        this.policy = policy;
        this.clock = clock;
        this.json = json;
        this.tx = new TransactionTemplate(txManager);
        this.limiter = limiter;
    }

    @Scheduled(fixedDelayString = "${app.dispatcher.poll-ms:1000}")
    void poll() {
        try {
            dispatchDue();
        } catch (RuntimeException e) {
            log.error("Dispatch pass failed", e);
        }
    }

    /** One pass. Returns how many send attempts were made. */
    public int dispatchDue() {
        Instant now = clock.instant();
        int reclaimed = notifications.reclaimExpiredLeases(now);
        if (reclaimed > 0) {
            log.warn("Reclaimed {} notification(s) whose dispatcher lease expired", reclaimed);
        }
        int attempted = 0;
        List<Notification> due = notifications.findDue(now, PageRequest.of(0, BATCH));
        for (Notification candidate : due) {
            if (!limiter.tryAcquire()) {
                break;
            }
            Instant claimedAt = clock.instant();
            // microseconds: that is all the database keeps, and the lease is compared for equality when the outcome is applied
            Instant lease = claimedAt.plus(LEASE).truncatedTo(ChronoUnit.MICROS);
            if (notifications.claim(candidate.getId(), lease, claimedAt) == 0) {
                continue; // someone else (or a manual action) got it first
            }
            attempted++;
            deliver(candidate.getId(), lease);
        }
        return attempted;
    }

    private void deliver(String id, Instant lease) {
        Notification n = notifications.findById(id).orElse(null);
        if (n == null) {
            return;
        }
        // Work on behalf of the request that caused this notification: same id in our logs and at the vendor.
        String correlationId = correlationIdFor(n);
        MDC.put(CorrelationIdFilter.MDC_KEY, correlationId);
        try {
            SendResult result;
            try {
                Map<String, Object> payload = json.readValue(n.getPayloadJson(), MAP);
                OutboundMessage message = new OutboundMessage(n.getRecipient(), n.getChannel().name(),
                        n.getTemplateKey(), payload);
                result = client.send(message, n.getId(), correlationId);
            } catch (JsonProcessingException e) {
                result = new SendResult.Permanent("stored payload is unreadable");
            } catch (RuntimeException e) {
                result = new SendResult.Retry(null, "unexpected error: " + e.getClass().getSimpleName());
            }
            SendResult outcome = result;
            try {
                tx.executeWithoutResult(status -> apply(id, outcome, lease));
            } catch (RuntimeException e) {
                // Recording the outcome failed. Count the attempt anyway, or the lease would expire and the same
                // message would be re-sent every 30 s with no attempt ever counted and no alert raised.
                log.error("Could not record the outcome of notification {}", id, e);
                try {
                    tx.executeWithoutResult(status -> apply(id,
                            new SendResult.Retry(null, "could not record the outcome"), lease));
                } catch (RuntimeException again) {
                    log.error("Could not record a fallback outcome for notification {}", id, again);
                }
            }
        } finally {
            MDC.remove(CorrelationIdFilter.MDC_KEY);
        }
    }

    private String correlationIdFor(Notification n) {
        String fromHistory = n.getHistoryId() == null ? null
                : history.findById(n.getHistoryId()).map(ClaimStatusHistory::getCorrelationId).orElse(null);
        return fromHistory != null && !fromHistory.isBlank() ? fromHistory : UUID.randomUUID().toString();
    }

    private void apply(String id, SendResult result, Instant lease) {
        Notification n = notifications.findById(id).orElseThrow();
        if (n.getStatus() != NotificationStatus.IN_FLIGHT || !lease.equals(n.getLockedUntil())) {
            // our lease expired and somebody else (another dispatcher, or an adjuster's retry) owns the row now
            log.warn("Discarding a stale send outcome for notification {}", id);
            return;
        }
        Instant now = clock.instant();
        int attempts = n.getAttempts() + 1;
        n.setAttempts(attempts);
        n.setLockedUntil(null);
        n.setUpdatedAt(now);

        if (result instanceof SendResult.Accepted accepted) {
            n.setStatus(NotificationStatus.SENT);
            n.setVendorMessageId(accepted.messageId());
            log.info("Notification {} ({} to {}) for {} sent, vendor message {}", n.getId(), n.getChannel(),
                    PiiMasker.mask(n.getRecipient()), n.getClaimId(), accepted.messageId());
            n.setNextAttemptAt(null);
            n.setLastError(null);
            for (Alert alert : alerts.findByNotificationId(n.getId())) {
                if (alert.getState() != AlertState.RESOLVED) {
                    alert.setState(AlertState.RESOLVED);
                }
            }
        } else if (result instanceof SendResult.Retry retry) {
            n.setLastError(truncate(retry.reason()));
            Optional<Instant> next = policy.nextAttemptAt(attempts, now, n.getBudgetStartedAt(), retry.retryAfter(),
                    random.nextDouble());
            if (next.isPresent()) {
                n.setStatus(NotificationStatus.PENDING);
                n.setNextAttemptAt(next.get());
                log.info("Notification {} for {} will be retried at {} after attempt {}: {}", n.getId(),
                        n.getClaimId(), next.get(), attempts, retry.reason());
            } else {
                fail(n, now, "gave up after " + attempts + " attempt(s): " + retry.reason());
            }
        } else if (result instanceof SendResult.Permanent permanent) {
            fail(n, now, permanent.reason());
        }
        notifications.save(n);
    }

    private void fail(Notification n, Instant now, String reason) {
        n.setStatus(NotificationStatus.FAILED);
        n.setNextAttemptAt(null);
        n.setLastError(truncate(reason));
        alerts.save(new Alert(n.getClaimId(), n.getId(), AlertType.DELIVERY_FAILED,
                "Could not deliver the '" + statusOf(n) + "' update for " + n.getClaimId() + " to "
                        + PiiMasker.mask(n.getRecipient()) + " (" + reason + "). Retry it or contact the customer.",
                now));
        log.warn("Notification {} for {} failed permanently: {}", n.getId(), n.getClaimId(), reason);
    }

    private String statusOf(Notification n) {
        try {
            Object status = json.readValue(n.getPayloadJson(), MAP).get("status");
            return status == null ? "status" : status.toString();
        } catch (JsonProcessingException e) {
            return "status";
        }
    }

    private static String truncate(String s) {
        return s == null ? null : (s.length() > 900 ? s.substring(0, 900) : s);
    }
}
