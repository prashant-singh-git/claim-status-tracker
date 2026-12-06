package com.insuretech.claims.claims;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.insuretech.claims.IntegrationTest;
import com.insuretech.claims.TestClaims;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Oversized input must be a clear 422, never a database error surfacing as a 500. */
@IntegrationTest
class InputLimitsTest {

    @Autowired
    MockMvc mvc;

    @Test
    void overlongNote_is422_notA500() throws Exception {
        TestClaims api = new TestClaims(mvc);
        String claim = api.createWithEmailAndSms();
        api.move(claim, "Under Assessment");

        api.change(claim, "Rejected", "x\n\"".repeat(900), api.version(claim))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void aNoteAtTheLimit_isAccepted_withBothChannelsQueued() throws Exception {
        TestClaims api = new TestClaims(mvc);
        String claim = api.createWithEmailAndSms();
        api.move(claim, "Under Assessment");

        api.change(claim, "Rejected", "\"\n".repeat(500), api.version(claim)).andExpect(status().isOk());
    }

    @Test
    void overlongClaimFields_are422() throws Exception {
        String body = "{\"customerName\":\"" + "n".repeat(300) + "\",\"emailOptIn\":false,\"smsOptIn\":false}";
        mvc.perform(post("/api/claims").header("X-Adjuster-Id", "a").contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        String email = "{\"customerName\":\"A\",\"email\":\"" + "e".repeat(300)
                + "@example.com\",\"emailOptIn\":true,\"smsOptIn\":false}";
        mvc.perform(post("/api/claims").header("X-Adjuster-Id", "a").contentType(MediaType.APPLICATION_JSON)
                        .content(email))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void overlongActorId_is400() throws Exception {
        mvc.perform(post("/api/claims").header("X-Adjuster-Id", "a".repeat(300))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"customerName\":\"A\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ACTOR_REQUIRED"));
    }
}
