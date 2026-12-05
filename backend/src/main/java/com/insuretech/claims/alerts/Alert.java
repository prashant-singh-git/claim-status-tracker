package com.insuretech.claims.alerts;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Something an adjuster must look at: a customer who could not be notified. */
@Entity
@Table(name = "alert")
public class Alert {

    @Id
    private String id;
    @Column(nullable = false)
    private String claimId;
    private String notificationId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AlertType type;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AlertState state;
    @Column(length = 1000)
    private String message;
    private Instant createdAt;
    private String acknowledgedBy;

    protected Alert() {
    }

    public Alert(String claimId, String notificationId, AlertType type, String message, Instant now) {
        this.id = UUID.randomUUID().toString();
        this.claimId = claimId;
        this.notificationId = notificationId;
        this.type = type;
        this.state = AlertState.OPEN;
        this.message = message;
        this.createdAt = now;
    }

    public String getId() { return id; }
    public String getClaimId() { return claimId; }
    public String getNotificationId() { return notificationId; }
    public AlertType getType() { return type; }
    public AlertState getState() { return state; }
    public void setState(AlertState state) { this.state = state; }
    public String getMessage() { return message; }
    public Instant getCreatedAt() { return createdAt; }
    public String getAcknowledgedBy() { return acknowledgedBy; }
    public void setAcknowledgedBy(String acknowledgedBy) { this.acknowledgedBy = acknowledgedBy; }
}
