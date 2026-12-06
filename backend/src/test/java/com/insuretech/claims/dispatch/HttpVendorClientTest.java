package com.insuretech.claims.dispatch;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** HttpVendorClient against a throwaway local HTTP server standing in for the vendor. */
class HttpVendorClientTest {

    interface Reply {
        void handle(HttpExchange ex) throws IOException;
    }

    HttpServer server;
    final AtomicReference<Reply> reply = new AtomicReference<>();
    final AtomicReference<String> seenKey = new AtomicReference<>();
    final AtomicReference<String> seenCorrelation = new AtomicReference<>();
    final AtomicReference<String> seenBody = new AtomicReference<>();
    final AtomicReference<String> seenPath = new AtomicReference<>();

    static final OutboundMessage MESSAGE = new OutboundMessage("priya.n@example.com", "EMAIL", "under-assessment",
            Map.of("claimNumber", "CLM-1001", "body", "hello"));

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            seenKey.set(ex.getRequestHeaders().getFirst("Idempotency-Key"));
            seenCorrelation.set(ex.getRequestHeaders().getFirst("X-Correlation-Id"));
            seenBody.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            seenPath.set(ex.getRequestURI().getPath());
            reply.get().handle(ex);
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    HttpVendorClient client() {
        return new HttpVendorClient(baseUrl(), Duration.ofSeconds(2));
    }

    static Reply respond(int status, String body, String... headers) {
        return ex -> {
            for (int i = 0; i < headers.length; i += 2) {
                ex.getResponseHeaders().add(headers[i], headers[i + 1]);
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                ex.getResponseBody().write(bytes);
            }
            ex.close();
        };
    }

    @Test
    void accepted_returnsMessageId_andSendsIdempotencyKeyAndCorrelationHeaders() {
        reply.set(respond(202, "{\"messageId\":\"msg-1\"}"));

        SendResult result = client().send(MESSAGE, "notif-123", "corr-9");

        assertThat(result).isEqualTo(new SendResult.Accepted("msg-1"));
        assertThat(seenKey.get()).isEqualTo("notif-123");
        assertThat(seenCorrelation.get()).isEqualTo("corr-9");
        assertThat(seenPath.get()).isEqualTo("/messages");
    }

    @Test
    void requestBody_hasRecipientChannelTemplatePayload() throws Exception {
        reply.set(respond(202, "{\"messageId\":\"msg-1\"}"));

        client().send(MESSAGE, "k", "c");

        JsonNode body = new ObjectMapper().readTree(seenBody.get());
        assertThat(body.get("recipient").asText()).isEqualTo("priya.n@example.com");
        assertThat(body.get("channel").asText()).isEqualTo("EMAIL");
        assertThat(body.get("template").asText()).isEqualTo("under-assessment");
        assertThat(body.get("payload").get("claimNumber").asText()).isEqualTo("CLM-1001");
    }

    @Test
    void status503_isRetry() {
        reply.set(respond(503, "{\"error\":\"temporarily unavailable\"}"));

        assertThat(client().send(MESSAGE, "k", "c")).isInstanceOf(SendResult.Retry.class)
                .satisfies(r -> assertThat(((SendResult.Retry) r).retryAfter()).isNull());
    }

    @Test
    void status500_isRetry() {
        reply.set(respond(500, "oops"));

        assertThat(client().send(MESSAGE, "k", "c")).isInstanceOf(SendResult.Retry.class);
    }

    @Test
    void status429_isRetryWithRetryAfter() {
        reply.set(respond(429, "{}", "Retry-After", "3"));

        SendResult result = client().send(MESSAGE, "k", "c");

        assertThat(result).isInstanceOf(SendResult.Retry.class);
        assertThat(((SendResult.Retry) result).retryAfter()).isEqualTo(Duration.ofSeconds(3));
    }

    @Test
    void status429_withoutUsableRetryAfter_isRetryWithNoDelayHint() {
        reply.set(respond(429, "{}", "Retry-After", "Wed, 21 Oct 2026 07:28:00 GMT"));

        SendResult result = client().send(MESSAGE, "k", "c");

        assertThat(result).isInstanceOf(SendResult.Retry.class);
        assertThat(((SendResult.Retry) result).retryAfter()).isNull();
    }

    @Test
    void status400_isPermanent() {
        reply.set(respond(400, "{\"error\":\"recipient and template are required\"}"));

        SendResult result = client().send(MESSAGE, "k", "c");

        assertThat(result).isInstanceOf(SendResult.Permanent.class);
        assertThat(((SendResult.Permanent) result).reason()).contains("400");
    }

    @Test
    void accepted202WithMalformedBody_isRetry() {
        reply.set(respond(202, "this is not json"));

        assertThat(client().send(MESSAGE, "k", "c")).isInstanceOf(SendResult.Retry.class);
    }

    @Test
    void accepted202WithoutMessageId_isRetry() {
        reply.set(respond(202, "{}"));
        assertThat(client().send(MESSAGE, "k", "c")).isInstanceOf(SendResult.Retry.class);

        reply.set(respond(202, "{\"messageId\":\"  \"}"));
        assertThat(client().send(MESSAGE, "k", "c")).isInstanceOf(SendResult.Retry.class);
    }

    @Test
    void accepted202WithEmptyBody_isRetry() {
        reply.set(respond(202, ""));

        assertThat(client().send(MESSAGE, "k", "c")).isInstanceOf(SendResult.Retry.class);
    }

    @Test
    void connectionRefused_isRetry() {
        String url = baseUrl();
        server.stop(0);

        SendResult result = new HttpVendorClient(url, Duration.ofSeconds(2)).send(MESSAGE, "k", "c");

        assertThat(result).isInstanceOf(SendResult.Retry.class);
    }

    @Test
    void slowResponseBeyondTimeout_isRetry() {
        reply.set(ex -> {
            try {
                Thread.sleep(800);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            respond(202, "{\"messageId\":\"late\"}").handle(ex);
        });

        SendResult result = new HttpVendorClient(baseUrl(), Duration.ofMillis(200)).send(MESSAGE, "k", "c");

        assertThat(result).isInstanceOf(SendResult.Retry.class);
    }
}
