package com.insuretech.claims.notify;

/** Outbox row lifecycle. DELIVERED and BOUNCED are reserved for the delivery-webhook stretch goal. */
public enum NotificationStatus {
    PENDING, IN_FLIGHT, SENT, FAILED, UNDELIVERABLE, DELIVERED, BOUNCED
}
