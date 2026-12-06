package com.insuretech.claims.notify;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Outbox row: the intent to notify a customer on one channel about one status change. */
@Entity
@Table(name = "notification", indexes = {
        @Index(name = "ix_notification_due", columnList = "status,nextAttemptAt"),
        @Index(name = "ix_notification_claim", columnList = "claimId")})
public class Notification {

    @Id
    private String id;
    @Column(nullable = false)
    private String claimId;
    private Long historyId;
    /** Per (claimId, channel) sequence; the dispatcher sends in this order. */
    private long seq;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Channel channel;
    private String recipient;
    private String templateKey;
    @Column(length = 10000)
    private String payloadJson;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NotificationStatus status;
    private int attempts;
    private Instant nextAttemptAt;
    private Instant lockedUntil;
    /** Start of the retry budget: creation, or the last manual retry. */
    private Instant budgetStartedAt;
    private String vendorMessageId;
    @Column(length = 1000)
    private String lastError;
    private Instant deliveredAt;
    private Instant createdAt;
    private Instant updatedAt;

    protected Notification() {
    }

    public Notification(String claimId, Long historyId, long seq, Channel channel, String recipient,
                        String templateKey, String payloadJson, NotificationStatus status, Instant now) {
        this.id = UUID.randomUUID().toString();
        this.claimId = claimId;
        this.historyId = historyId;
        this.seq = seq;
        this.channel = channel;
        this.recipient = recipient;
        this.templateKey = templateKey;
        this.payloadJson = payloadJson;
        this.status = status;
        this.nextAttemptAt = status == NotificationStatus.PENDING ? now : null;
        this.createdAt = now;
        this.budgetStartedAt = now;
        this.updatedAt = now;
    }

    public String getId() { return id; }
    public String getClaimId() { return claimId; }
    public Long getHistoryId() { return historyId; }
    public long getSeq() { return seq; }
    public Channel getChannel() { return channel; }
    public String getRecipient() { return recipient; }
    public String getTemplateKey() { return templateKey; }
    public String getPayloadJson() { return payloadJson; }
    public NotificationStatus getStatus() { return status; }
    public void setStatus(NotificationStatus status) { this.status = status; }
    public int getAttempts() { return attempts; }
    public void setAttempts(int attempts) { this.attempts = attempts; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public void setNextAttemptAt(Instant nextAttemptAt) { this.nextAttemptAt = nextAttemptAt; }
    public Instant getLockedUntil() { return lockedUntil; }
    public void setLockedUntil(Instant lockedUntil) { this.lockedUntil = lockedUntil; }
    public String getVendorMessageId() { return vendorMessageId; }
    public void setVendorMessageId(String vendorMessageId) { this.vendorMessageId = vendorMessageId; }
    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }
    public Instant getDeliveredAt() { return deliveredAt; }
    public void setDeliveredAt(Instant deliveredAt) { this.deliveredAt = deliveredAt; }
    public Instant getBudgetStartedAt() { return budgetStartedAt == null ? createdAt : budgetStartedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
