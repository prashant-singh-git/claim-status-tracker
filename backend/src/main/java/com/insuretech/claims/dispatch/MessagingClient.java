package com.insuretech.claims.dispatch;

/**
 * The port to the messaging vendor. The dispatcher depends on this interface only; swapping in the real vendor
 * means writing one new implementation and changing configuration.
 */
public interface MessagingClient {

    /**
     * Sends one message. Must never throw: every failure is returned as a {@link SendResult}.
     *
     * @param idempotencyKey identical on every retry of the same notification, so the vendor can deduplicate
     */
    SendResult send(OutboundMessage message, String idempotencyKey, String correlationId);
}
