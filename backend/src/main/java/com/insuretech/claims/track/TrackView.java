package com.insuretech.claims.track;

import java.time.Instant;
import java.util.List;

/**
 * What a customer may see. Deliberately small: first name only, no adjuster, version, contact details or alerts.
 * {@code note} is the adjuster's customer-facing note on the latest change (e.g. why a claim was rejected).
 */
public record TrackView(
        String claimNumber,
        String firstName,
        String status,
        String statusDisplay,
        String message,
        String nextSteps,
        String note,
        boolean terminal,
        List<Step> timeline,
        Instant updatedAt) {

    public record Step(String status, String display, Instant at) {
    }
}
