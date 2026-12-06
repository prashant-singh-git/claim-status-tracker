package com.insuretech.claims.dispatch;

import java.time.Duration;

/** Outcome of one send attempt, already classified so the dispatcher never inspects HTTP details. */
public sealed interface SendResult {

    /** The vendor accepted the message and gave it an id. */
    record Accepted(String messageId) implements SendResult {
    }

    /** Transient failure: try again later. {@code retryAfter} is the vendor's hint, or null. */
    record Retry(Duration retryAfter, String reason) implements SendResult {
    }

    /** The vendor will never accept this message as sent; retrying cannot help. */
    record Permanent(String reason) implements SendResult {
    }
}
