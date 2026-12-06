package com.insuretech.claims.track;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.insuretech.claims.IntegrationTest;
import com.insuretech.claims.TestClaims;
import com.insuretech.claims.notify.NotificationWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@IntegrationTest
class TrackApiTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    MockMvc mvc;
    @Autowired
    TrackEventHub hub;
    @SpyBean
    NotificationWriter writer;

    @AfterEach
    void resetSpy() {
        Mockito.reset(writer);
    }

    String trackingCodeOf(TestClaims api, String claim) throws Exception {
        return api.view(claim).get("trackingCode").asText();
    }

    JsonNode track(String code) throws Exception {
        return JSON.readTree(mvc.perform(get("/api/track/" + code)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
    }

    MvcResult subscribe(String code) throws Exception {
        return mvc.perform(get("/api/track/" + code + "/events").accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted()).andReturn();
    }

    @Test
    void track_returnsCustomerSafeFieldsOnly() throws Exception {
        TestClaims api = new TestClaims(mvc);
        String claim = api.createWithEmailAndSms();

        JsonNode view = track(trackingCodeOf(api, claim));

        Set<String> keys = new TreeSet<>();
        view.fieldNames().forEachRemaining(keys::add);
        assertThat(keys).containsExactlyInAnyOrder("claimNumber", "firstName", "status", "statusDisplay", "message",
                "nextSteps", "note", "terminal", "timeline", "updatedAt");
        assertThat(view.get("claimNumber").asText()).isEqualTo(claim);
        assertThat(view.get("firstName").asText()).isEqualTo("Test");
        assertThat(view.get("status").asText()).isEqualTo("Lodged");
        assertThat(view.get("terminal").asBoolean()).isFalse();
        assertThat(view.get("timeline")).hasSize(1);
        assertThat(view.get("timeline").get(0).get("status").asText()).isEqualTo("Lodged");
        assertThat(view.toString()).doesNotContain("test.person@example.com").doesNotContain("adj-1")
                .doesNotContain("+1555");
    }

    @Test
    void track_timelineIsOldestFirst() throws Exception {
        TestClaims api = new TestClaims(mvc);
        String claim = api.createWithEmailAndSms();
        api.move(claim, "Under Assessment");
        api.move(claim, "Approved");

        JsonNode view = track(trackingCodeOf(api, claim));

        assertThat(view.get("status").asText()).isEqualTo("Approved");
        List<String> order = new ArrayList<>();
        view.get("timeline").forEach(t -> order.add(t.get("status").asText()));
        assertThat(order).containsExactly("Lodged", "Under Assessment", "Approved");
    }

    @Test
    void track_rejected_includesNote_andIsTerminal() throws Exception {
        TestClaims api = new TestClaims(mvc);
        String claim = api.createWithEmailAndSms();
        api.move(claim, "Under Assessment");
        api.change(claim, "Rejected", "Policy had lapsed", api.version(claim)).andExpect(status().isOk());

        JsonNode view = track(trackingCodeOf(api, claim));

        assertThat(view.get("status").asText()).isEqualTo("Rejected");
        assertThat(view.get("note").asText()).isEqualTo("Policy had lapsed");
        assertThat(view.get("terminal").asBoolean()).isTrue();
    }

    @Test
    void track_unknownCode_returns404() throws Exception {
        mvc.perform(get("/api/track/NOSUCHCODE12")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRACKING_CODE_NOT_FOUND"));
    }

    @Test
    void sse_unknownCode_returns404() throws Exception {
        mvc.perform(get("/api/track/NOSUCHCODE12/events").accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isNotFound());
    }

    @Test
    void sse_emitsChangedAfterCommit() throws Exception {
        TestClaims api = new TestClaims(mvc);
        String claim = api.createWithEmailAndSms();
        MvcResult stream = subscribe(trackingCodeOf(api, claim));
        assertThat(stream.getResponse().getContentAsString()).doesNotContain("event:changed");

        api.move(claim, "Under Assessment");

        assertThat(stream.getResponse().getContentAsString()).contains("event:changed");
    }

    @Test
    void sse_onlyTheChangedClaimsSubscribersAreNotified() throws Exception {
        TestClaims api = new TestClaims(mvc);
        String changed = api.createWithEmailAndSms();
        String other = api.createWithEmailAndSms();
        MvcResult otherStream = subscribe(trackingCodeOf(api, other));

        api.move(changed, "Under Assessment");

        assertThat(otherStream.getResponse().getContentAsString()).doesNotContain("event:changed");
    }

    @Test
    void sse_noEventWhenStatusChangeRollsBack() throws Exception {
        TestClaims api = new TestClaims(mvc);
        String claim = api.createWithEmailAndSms();
        MvcResult stream = subscribe(trackingCodeOf(api, claim));
        doThrow(new IllegalStateException("outbox write failed")).when(writer).enqueue(any(), any(), any());

        assertThatThrownBy(() -> api.change(claim, "Under Assessment", null, 0))
                .hasRootCauseMessage("outbox write failed");

        assertThat(stream.getResponse().getContentAsString()).doesNotContain("event:changed");
    }

    @Test
    void sse_clientThatFailsToReceive_isRemovedFromHub() throws Exception {
        TestClaims api = new TestClaims(mvc);
        String claim = api.createWithEmailAndSms();
        String code = trackingCodeOf(api, claim);
        SseEmitter dead = new SseEmitter(0L) {
            @Override
            public void send(SseEventBuilder builder) throws IOException {
                throw new IOException("broken pipe"); // what a closed browser tab looks like
            }
        };
        hub.register(code, dead);
        assertThat(hub.subscriberCount(code)).isEqualTo(1);

        api.move(claim, "Under Assessment");

        assertThat(hub.subscriberCount(code)).isZero();
    }

    @Test
    void sse_completedEmitter_isRemovedFromHub() throws Exception {
        TestClaims api = new TestClaims(mvc);
        String claim = api.createWithEmailAndSms();
        String code = trackingCodeOf(api, claim);
        MvcResult stream = subscribe(code);
        assertThat(hub.subscriberCount(code)).isEqualTo(1);

        hub.closeAll(code); // timeout or a gone client ends the stream
        mvc.perform(asyncDispatch(stream)); // the servlet container then completes the request: callbacks run

        assertThat(hub.subscriberCount(code)).isZero();
    }
}
