package com.insuretech.claims.claims;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.insuretech.claims.IntegrationTest;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@IntegrationTest
class ClaimQueryTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    ClaimRepository claims;
    @Autowired
    StartupValidationRunner runner;

    @Test
    void getClaim_returnsAllowedNextFromRules() throws Exception {
        mvc.perform(get("/api/claims/CLM-1001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claimNumber").value("CLM-1001"))
                .andExpect(jsonPath("$.status").value("Lodged"))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.allowedNext", hasSize(2)))
                .andExpect(jsonPath("$.allowedNext[0].status").value("Under Assessment"))
                .andExpect(jsonPath("$.allowedNext[0].requiresNote").value(false))
                .andExpect(jsonPath("$.allowedNext[1].status").value("Rejected"))
                .andExpect(jsonPath("$.allowedNext[1].requiresNote").value(true))
                .andExpect(jsonPath("$.history", hasSize(1)))
                .andExpect(jsonPath("$.trackingCode", matchesPattern("^[A-Z2-7]{12}$")));
    }

    @Test
    void seedClaims_haveTheAppendixBStatuses() throws Exception {
        mvc.perform(get("/api/claims/CLM-1002")).andExpect(jsonPath("$.status").value("Under Assessment"));
        mvc.perform(get("/api/claims/CLM-1003")).andExpect(jsonPath("$.status").value("Awaiting Documents"));
    }

    @Test
    void search_matchesClaimNumberAndCustomerName_caseInsensitive() throws Exception {
        mvc.perform(get("/api/claims").param("q", "priya"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].claimNumber").value("CLM-1001"))
                .andExpect(jsonPath("$[0].customerName").value("Priya N."));
        mvc.perform(get("/api/claims").param("q", "clm-1002"))
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void list_withoutQuery_returnsAllClaims() throws Exception {
        mvc.perform(get("/api/claims")).andExpect(status().isOk());
        assertThat(claims.count()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void createClaim_startsLodged_withTrackingCode() throws Exception {
        mvc.perform(post("/api/claims")
                        .header("X-Adjuster-Id", "adj-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName":"Test Person","email":"t@example.com","phone":"+15550000009",
                                 "emailOptIn":true,"smsOptIn":false,"description":"Cracked windscreen"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("Lodged"))
                .andExpect(jsonPath("$.claimNumber", matchesPattern("^CLM-\\d{4,}$")))
                .andExpect(jsonPath("$.trackingCode", matchesPattern("^[A-Z2-7]{12}$")))
                .andExpect(jsonPath("$.history[0].actor").value("adj-1"));
    }

    @Test
    void createdClaimNumbers_areUniqueAndIncreasing() throws Exception {
        String body = """
                {"customerName":"Seq Person","emailOptIn":false,"smsOptIn":false,"description":"x"}""";
        String first = mvc.perform(post("/api/claims").header("X-Adjuster-Id", "a")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getContentAsString();
        String second = mvc.perform(post("/api/claims").header("X-Adjuster-Id", "a")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getContentAsString();
        assertThat(numberOf(second)).isGreaterThan(numberOf(first));
        assertThat(numberOf(first)).isGreaterThanOrEqualTo(1004);
    }

    @Test
    void createClaim_blankName_returns422_VALIDATION_FAILED() throws Exception {
        mvc.perform(post("/api/claims")
                        .header("X-Adjuster-Id", "adj-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerName\":\"  \",\"emailOptIn\":false,\"smsOptIn\":false}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void createClaim_withoutActorHeader_returns400_ACTOR_REQUIRED() throws Exception {
        mvc.perform(post("/api/claims")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerName\":\"A\",\"emailOptIn\":false,\"smsOptIn\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ACTOR_REQUIRED"));
    }

    @Test
    void getClaim_unknown_returns404() throws Exception {
        mvc.perform(get("/api/claims/CLM-9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CLAIM_NOT_FOUND"));
    }

    @Test
    @Transactional
    void startupValidationRunner_failsWhenAStoredClaimHasAnUnknownStatus() {
        Claim bad = new Claim();
        bad.setId("CLM-0001");
        bad.setStatus("Mystery");
        bad.setDescription("bad");
        bad.setTrackingCode("ZZZZZZZZZZZZ");
        bad.setCreatedAt(Instant.now());
        bad.setUpdatedAt(Instant.now());
        bad.setCustomer(claims.findById("CLM-1001").orElseThrow().getCustomer());
        claims.saveAndFlush(bad);

        assertThatThrownBy(() -> runner.run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Mystery");
    }

    private static int numberOf(String json) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("CLM-(\\d+)").matcher(json);
        assertThat(m.find()).isTrue();
        return Integer.parseInt(m.group(1));
    }
}
