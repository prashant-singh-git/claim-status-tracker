package com.insuretech.claims.dispatch;

import java.util.Map;

/** What the vendor needs to send one message. {@code payload} carries the rendered body and context. */
public record OutboundMessage(String recipient, String channel, String template, Map<String, Object> payload) {
}
