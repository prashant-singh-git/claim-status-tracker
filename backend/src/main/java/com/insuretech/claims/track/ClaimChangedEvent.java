package com.insuretech.claims.track;

/** Published inside the status-change transaction; delivered to tracker pages only if that transaction commits. */
public record ClaimChangedEvent(String trackingCode) {
}
