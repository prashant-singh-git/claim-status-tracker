package com.insuretech.claims.dispatch;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.insuretech.claims.config.AppProperties;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * HTTP adapter for the vendor's {@code POST /messages}. Classifies every outcome:
 * 202 with a message id is Accepted; 429, 5xx, timeouts, connection errors and unreadable 202s are Retry
 * (a 202 we cannot read is never treated as sent, and never dropped); any other 4xx is Permanent.
 */
@Component
public class HttpVendorClient implements MessagingClient {

    private final String baseUrl;
    private final Duration timeout;
    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    public HttpVendorClient(AppProperties props) {
        this(props.vendorBaseUrl(), Duration.ofMillis(props.vendorTimeoutMs()));
    }

    public HttpVendorClient(String baseUrl, Duration timeout) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public SendResult send(OutboundMessage message, String idempotencyKey, String correlationId) {
        HttpResponse<String> response;
        try {
            String body = json.writeValueAsString(Map.of(
                    "recipient", message.recipient(),
                    "channel", message.channel(),
                    "template", message.template(),
                    "payload", message.payload()));
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + "/messages"))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("Idempotency-Key", idempotencyKey)
                    .POST(HttpRequest.BodyPublishers.ofString(body));
            if (correlationId != null) {
                request.header("X-Correlation-Id", correlationId);
            }
            response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new SendResult.Retry(null, "interrupted while calling the vendor");
        } catch (JsonProcessingException e) {
            return new SendResult.Permanent("message could not be serialised");
        } catch (IOException e) {
            return new SendResult.Retry(null, "vendor unreachable: " + e.getClass().getSimpleName());
        }
        return classify(response);
    }

    private SendResult classify(HttpResponse<String> response) {
        int status = response.statusCode();
        if (status == 202) {
            return readMessageId(response.body());
        }
        if (status == 429) {
            return new SendResult.Retry(retryAfter(response), "rate limited (HTTP 429)");
        }
        if (status >= 500) {
            return new SendResult.Retry(null, "vendor error (HTTP " + status + ")");
        }
        return new SendResult.Permanent("rejected by vendor (HTTP " + status + ")");
    }

    private SendResult readMessageId(String body) {
        try {
            JsonNode id = json.readTree(body == null ? "" : body).path("messageId");
            if (id.isTextual() && !id.asText().isBlank()) {
                return new SendResult.Accepted(id.asText());
            }
        } catch (JsonProcessingException e) {
            // fall through: an unreadable acknowledgement is retried, never trusted
        }
        return new SendResult.Retry(null, "vendor acknowledged without a usable message id");
    }

    private static Duration retryAfter(HttpResponse<String> response) {
        return response.headers().firstValue("Retry-After").map(value -> {
            try {
                long seconds = Long.parseLong(value.trim());
                return seconds >= 0 ? Duration.ofSeconds(seconds) : null;
            } catch (NumberFormatException e) {
                return null; // HTTP-date form is not supported; the dispatcher falls back to its own backoff
            }
        }).orElse(null);
    }
}
