package com.insuretech.claims.claims;

import com.insuretech.claims.alerts.Alert;
import com.insuretech.claims.notify.Notification;
import com.insuretech.claims.web.PiiMasker;
import java.time.Instant;
import java.util.List;

/** Everything the adjuster screen needs for one claim, including which statuses it may move to next. */
public record ClaimView(
        String claimNumber,
        String customerName,
        String description,
        String status,
        String statusDisplay,
        long version,
        String trackingCode,
        List<AllowedNext> allowedNext,
        List<HistoryEntry> history,
        List<NotificationView> notifications,
        List<AlertView> alerts) {

    public record AllowedNext(String status, boolean requiresNote) {
    }

    public record HistoryEntry(String fromStatus, String toStatus, String note, String actor, Instant at) {
    }

    public record NotificationView(String id, String channel, String recipient, String templateKey, String status,
                                   int attempts, String lastError, Instant updatedAt) {

        public static NotificationView from(Notification n) {
            return new NotificationView(n.getId(), n.getChannel().name(), PiiMasker.mask(n.getRecipient()),
                    n.getTemplateKey(), n.getStatus().name(), n.getAttempts(), n.getLastError(), n.getUpdatedAt());
        }
    }

    public record AlertView(String id, String type, String state, String message, String notificationId,
                            Instant createdAt) {

        public static AlertView from(Alert a) {
            return new AlertView(a.getId(), a.getType().name(), a.getState().name(), a.getMessage(),
                    a.getNotificationId(), a.getCreatedAt());
        }
    }
}
