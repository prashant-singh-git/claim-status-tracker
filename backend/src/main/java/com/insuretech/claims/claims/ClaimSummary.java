package com.insuretech.claims.claims;

/** One row of the adjuster's claim list. */
public record ClaimSummary(String claimNumber, String customerName, String status, long openAlertCount) {
}
