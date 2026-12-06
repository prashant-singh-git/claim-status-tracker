package com.insuretech.claims.alerts;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AlertService {

    /** An alert for the adjuster's list: the alert plus the claim it concerns. */
    public record AlertSummary(String id, String claimNumber, String type, String state, String message,
                               String notificationId, java.time.Instant createdAt, String acknowledgedBy) {
        static AlertSummary from(Alert a) {
            return new AlertSummary(a.getId(), a.getClaimId(), a.getType().name(), a.getState().name(),
                    a.getMessage(), a.getNotificationId(), a.getCreatedAt(), a.getAcknowledgedBy());
        }
    }

    private final AlertRepository alerts;

    public AlertService(AlertRepository alerts) {
        this.alerts = alerts;
    }

    @Transactional(readOnly = true)
    public List<AlertSummary> list(AlertState state) {
        return alerts.findByStateOrderByCreatedAtDesc(state).stream().map(AlertSummary::from).toList();
    }

    @Transactional
    public AlertSummary acknowledge(String id, String actor) {
        Alert alert = alerts.findById(id).orElseThrow(() -> new AlertNotFoundException(id));
        if (alert.getState() == AlertState.OPEN) {
            alert.setState(AlertState.ACKNOWLEDGED);
            alert.setAcknowledgedBy(actor);
        }
        return AlertSummary.from(alert);
    }

    public static class AlertNotFoundException extends RuntimeException {
        public AlertNotFoundException(String id) {
            super("No alert " + id);
        }
    }
}
