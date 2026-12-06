package com.insuretech.vendorstub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = {"stub.failure-rate=0", "stub.min-latency-ms=0", "stub.max-latency-ms=0"})
@AutoConfigureMockMvc
class MessageControllerTest {

    @TestConfiguration
    static class ClockConfig {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock();
        }
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    MutableClock clock;

    static final String BODY = """
            {"recipient":"priya.n@example.com","channel":"EMAIL","template":"under-assessment",
             "payload":{"claimNumber":"CLM-1001","body":"hello"}}""";

    @BeforeEach
    void reset() throws Exception {
        clock.set(java.time.Instant.parse("2026-12-05T10:00:00Z"));
        mvc.perform(post("/admin/reset")).andExpect(status().isNoContent());
        setFailureRate(0);
    }

    ResultActions send(String idempotencyKey) throws Exception {
        var req = post("/messages").contentType(MediaType.APPLICATION_JSON).content(BODY);
        if (idempotencyKey != null) {
            req = req.header("Idempotency-Key", idempotencyKey);
        }
        return mvc.perform(req);
    }

    void setFailureRate(double rate) throws Exception {
        mvc.perform(put("/admin/config").contentType(MediaType.APPLICATION_JSON)
                .content("{\"failureRate\":" + rate + "}")).andExpect(status().isOk());
    }

    String idOf(ResultActions r) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.messageId");
    }

    @Test
    void accepts_returns202_withMessageId() throws Exception {
        send(null).andExpect(status().isAccepted()).andExpect(jsonPath("$.messageId").isNotEmpty());
    }

    @Test
    void sameIdempotencyKey_returnsOriginalId_andStoresOnce() throws Exception {
        String first = idOf(send("key-1").andExpect(status().isAccepted()));
        String second = idOf(send("key-1").andExpect(status().isAccepted()));

        assertThat(second).isEqualTo(first);
        mvc.perform(get("/admin/messages")).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void differentKeys_storeSeparately() throws Exception {
        String a = idOf(send("key-a"));
        String b = idOf(send("key-b"));

        assertThat(a).isNotEqualTo(b);
        mvc.perform(get("/admin/messages")).andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void failureRate1_returns503_andDoesNotStore() throws Exception {
        setFailureRate(1.0);

        send("key-1").andExpect(status().isServiceUnavailable());

        mvc.perform(get("/admin/messages")).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void retryWithSameKeyAfter503_succeeds_whenFailureRateDropped() throws Exception {
        setFailureRate(1.0);
        send("key-1").andExpect(status().isServiceUnavailable());

        setFailureRate(0);
        send("key-1").andExpect(status().isAccepted());

        mvc.perform(get("/admin/messages")).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void sixthCallWithinOneSecond_returns429_withRetryAfter() throws Exception {
        for (int i = 0; i < 5; i++) {
            send("k" + i).andExpect(status().isAccepted());
        }

        send("k5").andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "1"));

        clock.advance(Duration.ofMillis(1001));
        send("k5").andExpect(status().isAccepted());
    }

    @Test
    void idempotencyKeyExpiresAfter24h() throws Exception {
        String first = idOf(send("key-1"));

        clock.advance(Duration.ofHours(24).plusSeconds(1));
        String second = idOf(send("key-1"));

        assertThat(second).isNotEqualTo(first);
        mvc.perform(get("/admin/messages")).andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void sameKeyWithin24h_stillDeduplicates() throws Exception {
        String first = idOf(send("key-1"));

        clock.advance(Duration.ofHours(23));

        assertThat(idOf(send("key-1"))).isEqualTo(first);
    }

    @Test
    void adminMessages_listsStoredMessages_newestFirst() throws Exception {
        send("key-1");
        clock.advance(Duration.ofSeconds(2));
        send("key-2");

        mvc.perform(get("/admin/messages"))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].idempotencyKey").value("key-2"))
                .andExpect(jsonPath("$[0].recipient").value("priya.n@example.com"))
                .andExpect(jsonPath("$[0].template").value("under-assessment"))
                .andExpect(jsonPath("$[1].idempotencyKey").value("key-1"));
    }

    @Test
    void missingRecipientOrTemplate_returns400() throws Exception {
        mvc.perform(post("/messages").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"channel\":\"EMAIL\",\"template\":\"t\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/messages").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recipient\":\"a@b.co\",\"channel\":\"EMAIL\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void adminConfig_rejectsOutOfRangeValues() throws Exception {
        mvc.perform(put("/admin/config").contentType(MediaType.APPLICATION_JSON).content("{\"failureRate\":2}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/admin/config").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"minLatencyMs\":500,\"maxLatencyMs\":100}"))
                .andExpect(status().isBadRequest());
    }
}
