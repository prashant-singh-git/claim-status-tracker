package com.insuretech.claims.claims;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.insuretech.claims.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@IntegrationTest
class ClaimStatusChangeTest {

    @Autowired
    MockMvc mvc;

    // ---- helpers: every test works on its own fresh claim so tests never interfere ----

    String newClaim() throws Exception {
        String json = mvc.perform(post("/api/claims").header("X-Adjuster-Id", "setup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerName\":\"T Person\",\"emailOptIn\":false,\"smsOptIn\":false}"))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.claimNumber");
    }

    long versionOf(String claim) throws Exception {
        String json = mvc.perform(get("/api/claims/" + claim)).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.version")).longValue();
    }

    ResultActions change(String claim, String to, String note, Long version, String actor) throws Exception {
        StringBuilder body = new StringBuilder("{");
        body.append(to == null ? "\"toStatus\":null" : "\"toStatus\":\"" + to + "\"");
        if (note != null) {
            body.append(",\"note\":\"").append(note).append("\"");
        }
        if (version != null) {
            body.append(",\"version\":").append(version);
        }
        body.append("}");
        var req = post("/api/claims/" + claim + "/status").contentType(MediaType.APPLICATION_JSON)
                .content(body.toString());
        if (actor != null) {
            req = req.header("X-Adjuster-Id", actor);
        }
        return mvc.perform(req);
    }

    void move(String claim, String to) throws Exception {
        String note = (to.equals("Rejected") || to.equals("Awaiting Documents")) ? "because" : null;
        change(claim, to, note, versionOf(claim), "adj-1").andExpect(status().isOk());
    }

    // ---- tests ----

    @Test
    void validTransition_updatesStatus_bumpsVersion_writesAudit() throws Exception {
        String claim = newClaim();

        change(claim, "Under Assessment", null, 0L, "adj-7")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Under Assessment"))
                .andExpect(jsonPath("$.version").value(1));

        mvc.perform(get("/api/claims/" + claim))
                .andExpect(jsonPath("$.history", hasSize(2)))
                .andExpect(jsonPath("$.history[0].actor").value("adj-7"))
                .andExpect(jsonPath("$.history[0].fromStatus").value("Lodged"))
                .andExpect(jsonPath("$.history[0].toStatus").value("Under Assessment"))
                .andExpect(jsonPath("$.history[0].at").isNotEmpty());
    }

    @Test
    void validTransition_withNote_storesTheNoteInTheAudit() throws Exception {
        String claim = newClaim();
        change(claim, "Rejected", "Policy lapsed", 0L, "adj-1").andExpect(status().isOk());

        mvc.perform(get("/api/claims/" + claim))
                .andExpect(jsonPath("$.history[0].note").value("Policy lapsed"));
    }

    @Test
    void invalidTransition_returns422_andChangesNothing() throws Exception {
        String claim = newClaim();

        change(claim, "Approved", null, 0L, "adj-1")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSITION"));

        mvc.perform(get("/api/claims/" + claim))
                .andExpect(jsonPath("$.status").value("Lodged"))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.history", hasSize(1)));
    }

    @Test
    void terminalStatus_cannotMove() throws Exception {
        String claim = newClaim();
        move(claim, "Under Assessment");
        move(claim, "Approved");
        move(claim, "Settled");

        change(claim, "Approved", null, versionOf(claim), "adj-1")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSITION"));
    }

    @Test
    void rejectWithoutNote_returns422_NOTE_REQUIRED() throws Exception {
        String claim = newClaim();
        change(claim, "Rejected", null, 0L, "adj-1")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("NOTE_REQUIRED"));
    }

    @Test
    void whitespaceOnlyNote_returns422_NOTE_REQUIRED_forRejectedAndAwaitingDocuments() throws Exception {
        String lodged = newClaim();
        change(lodged, "Rejected", "   ", 0L, "adj-1")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("NOTE_REQUIRED"));

        String underAssessment = newClaim();
        move(underAssessment, "Under Assessment");
        change(underAssessment, "Awaiting Documents", "  ", versionOf(underAssessment), "adj-1")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("NOTE_REQUIRED"));
    }

    @Test
    void unknownOrNullToStatus_returns422_UNKNOWN_STATUS() throws Exception {
        String claim = newClaim();
        for (String bad : new String[] {null, "approved", "Foo", ""}) {
            change(claim, bad, null, 0L, "adj-1")
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("UNKNOWN_STATUS"));
        }
    }

    @Test
    void missingOrBlankActorHeader_returns400_ACTOR_REQUIRED() throws Exception {
        String claim = newClaim();
        change(claim, "Under Assessment", null, 0L, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ACTOR_REQUIRED"));
        change(claim, "Under Assessment", null, 0L, "   ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ACTOR_REQUIRED"));
        assertThat(versionOf(claim)).isZero();
    }

    @Test
    void missingVersion_returns422_VALIDATION_FAILED() throws Exception {
        String claim = newClaim();
        change(claim, "Under Assessment", null, null, "adj-1")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void unknownClaim_returns404() throws Exception {
        change("CLM-9999", "Under Assessment", null, 0L, "adj-1")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CLAIM_NOT_FOUND"));
    }

    @Test
    void staleVersion_returns409_withCurrentState() throws Exception {
        String claim = newClaim();
        move(claim, "Under Assessment"); // like CLM-1002: starts Under Assessment, version 1
        long seenByBoth = versionOf(claim);

        change(claim, "Approved", null, seenByBoth, "adjuster-A").andExpect(status().isOk());

        change(claim, "Rejected", "too late", seenByBoth, "adjuster-B")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"))
                .andExpect(jsonPath("$.current.status").value("Approved"))
                .andExpect(jsonPath("$.current.version").value(seenByBoth + 1));

        mvc.perform(get("/api/claims/" + claim)).andExpect(jsonPath("$.status").value("Approved"));
    }

    @Test
    void concurrentRequests_exactlyOneWins() throws Exception {
        String claim = newClaim();
        move(claim, "Under Assessment");
        long version = versionOf(claim);

        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Callable<Integer>> tasks = List.of(
                () -> { go.await(); return change(claim, "Approved", null, version, "A").andReturn().getResponse().getStatus(); },
                () -> { go.await(); return change(claim, "Rejected", "no", version, "B").andReturn().getResponse().getStatus(); });
        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> t : tasks) {
            futures.add(pool.submit(t));
        }
        go.countDown();
        List<Integer> codes = new ArrayList<>();
        for (Future<Integer> f : futures) {
            codes.add(f.get());
        }
        pool.shutdown();
        Collections.sort(codes);

        assertThat(codes).containsExactly(200, 409);
        assertThat(versionOf(claim)).isEqualTo(version + 1);
        // exactly one new audit row was written for the winner
        mvc.perform(get("/api/claims/" + claim)).andExpect(jsonPath("$.history", hasSize(3)));
    }
}
